FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace

COPY pom.xml ./
RUN mvn -B -DskipTests dependency:go-offline

COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre-noble

ENV TZ=Europe/Berlin \
    JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -Djava.awt.headless=true"

WORKDIR /app

RUN apt-get update && \
    DEBIAN_FRONTEND=noninteractive apt-get upgrade -y && \
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        fontconfig \
        fonts-dejavu-core \
        fonts-liberation2 \
        fonts-noto-core && \
    rm -rf /var/lib/apt/lists/*

# Optional: Microsoft Core Fonts (Arial, Times New Roman, Comic Sans etc.).
# Kann fehlschlagen, wenn der Download von SourceForge blockiert ist.
RUN apt-get update && \
    DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends \
        cabextract wget && \
    echo ttf-mscorefonts-installer msttcorefonts/accepted-mscorefonts-eula select true | debconf-set-selections && \
    (apt-get install -y ttf-mscorefonts-installer || true) && \
    rm -rf /var/lib/apt/lists/*

RUN useradd --system --uid 10001 --create-home --home-dir /home/instagram instagram

COPY --from=build --chown=instagram:instagram /workspace/target/*.jar /app/app.jar
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources /app/src/main/resources
COPY --chown=instagram:instagram docker/defaults/ /app/src/main/resources/
COPY --chown=instagram:instagram fonts/ /app/fonts/

# Reference copy of static resources. /app/src/main/resources is often a
# Docker volume, so image updates would otherwise be hidden by stale volume
# contents (e.g. old template formats). The entrypoint re-syncs these on start.
RUN mkdir -p /app/.image/resources /app/.image/defaults/templates /app/.image/defaults/teamlogos /app/.image/defaults/players
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources/pictures/template/ /app/.image/resources/pictures/template/
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources/pictures/sponsor/ /app/.image/resources/pictures/sponsor/
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources/fonts/ /app/.image/resources/fonts/
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources/static/ /app/.image/resources/static/
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources/application.properties /app/.image/resources/application.properties

# Reference copies of default templates, team logos and player photos for first-time seeding
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources/templates/ /app/.image/defaults/templates/
COPY --chown=instagram:instagram docker/defaults/templates/ /app/.image/defaults/templates/
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources/pictures/teamlogos/ /app/.image/defaults/teamlogos/
COPY --from=build --chown=instagram:instagram /workspace/src/main/resources/pictures/players/ /app/.image/defaults/players/
RUN rm -f /app/.image/defaults/templates/googleCred.json

RUN cat > /app/entrypoint.sh <<'EOF'
#!/bin/sh
set -e

# Sync static resources from the image reference into the runtime directory.
# /app/src/main/resources may be a Docker volume; image updates would otherwise
# be hidden by stale volume contents (e.g. old JPG templates vs new PNG ones).
IMAGE_RES="/app/.image/resources"
IMAGE_DEFAULTS="/app/.image/defaults"
RUNTIME_RES="/app/src/main/resources"

# Ensure write directories exist
mkdir -p "$RUNTIME_RES/save/youth" "$RUNTIME_RES/templates" "$RUNTIME_RES/pictures/teamlogos" "$RUNTIME_RES/pictures/players"

if [ -d "$IMAGE_RES" ]; then
    # Fully replace picture templates so format/name changes always win.
    for dir in pictures/template; do
        if [ -d "$IMAGE_RES/$dir" ]; then
            rm -rf "$RUNTIME_RES/$dir"
            mkdir -p "$RUNTIME_RES/$dir"
            cp -rT "$IMAGE_RES/$dir" "$RUNTIME_RES/$dir"
        fi
    done

    # Additively sync other static assets; existing files are overwritten by name
    # but files that are no longer in the image are not removed.
    for dir in pictures/sponsor fonts static; do
        if [ -d "$IMAGE_RES/$dir" ]; then
            mkdir -p "$RUNTIME_RES/$dir"
            cp -rT "$IMAGE_RES/$dir" "$RUNTIME_RES/$dir"
        fi
    done

    cp -f "$IMAGE_RES/application.properties" "$RUNTIME_RES/application.properties" 2>/dev/null || true
fi

# Seed default JSON templates (coordinates.json, teamInfo.json, clubs.json, players.json, etc.)
# ONLY if they do not exist yet in runtime directory. Never overwrite existing files!
if [ -d "$IMAGE_DEFAULTS/templates" ]; then
    for f in "$IMAGE_DEFAULTS/templates"/*.json; do
        [ -e "$f" ] || continue
        base=$(basename "$f")
        if [ ! -f "$RUNTIME_RES/templates/$base" ]; then
            echo "[Entrypoint] Initializing default template: $base"
            cp "$f" "$RUNTIME_RES/templates/$base"
        else
            echo "[Entrypoint] Preserving existing template: $base"
        fi
    done
fi

# Seed default team logos without overwriting user-uploaded / existing logos
if [ -d "$IMAGE_DEFAULTS/teamlogos" ]; then
    cp -n "$IMAGE_DEFAULTS/teamlogos"/* "$RUNTIME_RES/pictures/teamlogos/" 2>/dev/null || true
fi

# Seed default player photos without overwriting user-uploaded / existing photos
if [ -d "$IMAGE_DEFAULTS/players" ]; then
    cp -n "$IMAGE_DEFAULTS/players"/* "$RUNTIME_RES/pictures/players/" 2>/dev/null || true
fi

exec java $JAVA_OPTS -jar /app/app.jar
EOF
RUN sed -i 's/\r$//' /app/entrypoint.sh && chmod +x /app/entrypoint.sh && chown instagram:instagram /app/entrypoint.sh

RUN mkdir -p /app/src/main/resources/save/youth /app/config /app/tokens \
    && chown -R instagram:instagram /app/src/main/resources /app/config /app/tokens /home/instagram

USER instagram

EXPOSE 8080

ENTRYPOINT ["/app/entrypoint.sh"]

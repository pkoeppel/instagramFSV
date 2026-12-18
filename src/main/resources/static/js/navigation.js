document.addEventListener('DOMContentLoaded', async () => {
    const header = document.querySelector('.app-header');
    if (!header) return;

    const user = await loadCurrentUser();
    const isAllowed = link => !link.roles || link.roles.some(role => user.roles.includes(role));

    const links = [
        {id: 'home', label: 'Start', href: '/index.html', roles: null},
        {id: 'men-matchday', label: 'Herren Vorschau', href: '/pages/men/matchday-men.html', roles: ['ADMIN', 'MEN_WORKER']},
        {id: 'men-lineup', label: 'Herren Aufstellung', href: '/pages/men/lineup-men.html', roles: ['ADMIN', 'MEN_WORKER']},
        {id: 'men-halftime', label: 'Herren Halbzeitstand', href: '/pages/men/halftime-men.html', roles: ['ADMIN', 'MEN_WORKER']},
        {id: 'men-finish', label: 'Herren Endstand', href: '/pages/men/finish-men.html', roles: ['ADMIN', 'MEN_WORKER']},
        {id: 'men-result', label: 'Herren Spielbericht', href: '/pages/men/result-men.html', roles: ['ADMIN', 'MEN_WORKER']},
        {id: 'youth-matchday', label: 'Kids Spieltag', href: '/pages/youth/matchday-youth.html', roles: ['ADMIN', 'YOUTH_WORKER']},
        {id: 'youth-result', label: 'Kids Ergebnis', href: '/pages/youth/result-youth.html', roles: ['ADMIN', 'YOUTH_WORKER']},
        {id: 'birthday', label: 'Geburtstag', href: '/pages/birthday.html', roles: ['ADMIN', 'MEN_WORKER']},
        {id: 'add-team', label: 'Team anlegen', href: '/pages/addTeam.html', roles: ['ADMIN']},
        {id: 'players', label: 'Spieler', href: '/pages/players.html', roles: ['ADMIN']},
        {id: 'settings', label: 'Einstellungen', href: '/pages/changeTemplates.html', roles: ['ADMIN']},
        {id: 'designer', label: 'Designer', href: '/pages/coordinates.html', roles: ['ADMIN']}
    ];
    const activePage = header.dataset.active;
    const brand = document.createElement('a');
    brand.className = 'app-brand';
    brand.href = '/index.html';
    brand.textContent = 'Instagram FSV';

    const toggle = document.createElement('button');
    toggle.className = 'nav-toggle';
    toggle.type = 'button';
    toggle.setAttribute('aria-label', 'Navigation öffnen');
    toggle.setAttribute('aria-expanded', 'false');
    toggle.textContent = 'Menü';

    const navigation = document.createElement('nav');
    navigation.className = 'app-navigation';
    navigation.setAttribute('aria-label', 'Hauptnavigation');
    links.filter(isAllowed).forEach(link => {
        const anchor = document.createElement('a');
        anchor.href = link.href;
        anchor.textContent = link.label;
        if (link.id === activePage) {
            anchor.classList.add('active');
            anchor.setAttribute('aria-current', 'page');
        }
        navigation.appendChild(anchor);
    });

    toggle.addEventListener('click', () => {
        const open = navigation.classList.toggle('open');
        toggle.setAttribute('aria-expanded', String(open));
    });

    const logoutForm = document.createElement('form');
    logoutForm.method = 'post';
    logoutForm.action = '/logout';
    logoutForm.hidden = true;
    const csrfField = document.createElement('input');
    csrfField.type = 'hidden';
    csrfField.name = '_csrf';
    logoutForm.append(csrfField);
    const logout = document.createElement('a');
    logout.href = '#';
    logout.textContent = 'Abmelden';
    logout.addEventListener('click', event => {
        event.preventDefault();
        const xsrfCookie = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/);
        csrfField.value = xsrfCookie ? decodeURIComponent(xsrfCookie[1]) : '';
        logoutForm.submit();
    });
    navigation.appendChild(logout);

    document.querySelectorAll('.dashboard-card').forEach(card => {
        const path = new URL(card.getAttribute('href'), window.location.href).pathname;
        const link = links.find(item => item.href === path);
        if (link && !isAllowed(link)) card.hidden = true;
    });
    document.querySelectorAll('.content-card').forEach(section => {
        const cards = section.querySelectorAll('.dashboard-card');
        if (cards.length > 0 && section.querySelectorAll('.dashboard-card:not([hidden])').length === 0) section.hidden = true;
    });

    header.append(brand, toggle, navigation, logoutForm);
});

async function loadCurrentUser() {
    try {
        const response = await fetch(window.location.origin + '/getCurrentUser');
        if (!response.ok) throw new Error('HTTP ' + response.status);
        return await response.json();
    } catch (error) {
        console.warn('Benutzerrechte konnten nicht geladen werden', error);
        return {roles: []};
    }
}

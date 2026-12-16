function deleteClub() {
    const club = document.getElementById('club').value;
    if (!club) {
        showStatusMessage("Bitte einen Verein auswählen.", "error");
        return;
    }
    if (!confirm(`Verein „${club}“ wirklich löschen?`)) return;
    let formData = new FormData();
    formData.append("club", club);
    setPageBusy(true);
    showStatusMessage(`Verein „${club}“ wird gelöscht ...`, "pending");
    fetch(window.location.origin + '/deleteClub', {
        method: 'DELETE',
        mode: 'cors',
        cache: 'no-cache',
        credentials: 'same-origin',
        redirect: 'follow',
        referrerPolicy: 'no-referrer',
        body: formData,
    })
        .then(async response => {
            if (!response.ok) throw new Error(await response.text());
            invalidateClubCache();
            await fillDataList(document.getElementById('clubs'));
            document.getElementById('club').value = '';
            showStatusMessage(`Verein „${club}“ wurde gelöscht.`, "success");
        })
        .catch((error) => {
            showStatusMessage("Fehler beim Löschen: " + error.message, "error");
            console.error('Error: ', error);
        })
        .finally(() => setPageBusy(false));
}


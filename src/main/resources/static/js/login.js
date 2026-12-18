document.addEventListener('DOMContentLoaded', () => {
    const params = new URLSearchParams(window.location.search);
    if (params.has('error')) {
        document.getElementById('loginError').classList.add('error');
    }
    if (params.has('logout')) {
        document.getElementById('logoutInfo').classList.add('success');
    }
    document.getElementById('loginForm').addEventListener('submit', () => {
        const xsrfCookie = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/);
        document.getElementById('csrfToken').value = xsrfCookie ? decodeURIComponent(xsrfCookie[1]) : '';
    });
});

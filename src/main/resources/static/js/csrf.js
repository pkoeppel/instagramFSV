(function () {
    const nativeFetch = window.fetch.bind(window);
    const safeMethods = ['GET', 'HEAD', 'OPTIONS', 'TRACE'];

    function readCookie(name) {
        const prefix = name + '=';
        const entry = document.cookie.split('; ').find(part => part.startsWith(prefix));
        return entry ? decodeURIComponent(entry.substring(prefix.length)) : null;
    }

    window.fetch = (input, init = {}) => {
        const method = (init.method || 'GET').toUpperCase();
        const token = readCookie('XSRF-TOKEN');
        if (safeMethods.includes(method) || !token) {
            return nativeFetch(input, init);
        }
        const headers = new Headers(init.headers || {});
        headers.set('X-XSRF-TOKEN', token);
        return nativeFetch(input, {...init, headers});
    };
})();

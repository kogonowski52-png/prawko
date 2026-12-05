'use strict';

try {
    const theme = localStorage.getItem('zdajko-promo-theme');
    if (theme === 'light' || theme === 'dark') document.documentElement.dataset.theme = theme;
} catch {
    // When storage is unavailable, the system theme applies.
}

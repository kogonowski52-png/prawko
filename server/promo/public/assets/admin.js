'use strict';

const themeButton = document.querySelector('#theme');
const systemDark = matchMedia('(prefers-color-scheme: dark)');

function themeLabel() {
    if (!themeButton) return;
    const dark = document.documentElement.dataset.theme
        ? document.documentElement.dataset.theme === 'dark'
        : systemDark.matches;
    themeButton.textContent = dark ? 'Jasny motyw' : 'Ciemny motyw';
    themeButton.setAttribute('aria-pressed', String(dark));
}

themeLabel();
systemDark.addEventListener('change', themeLabel);
themeButton?.addEventListener('click', () => {
    const theme = themeButton.getAttribute('aria-pressed') === 'true' ? 'light' : 'dark';
    document.documentElement.dataset.theme = theme;
    try { localStorage.setItem('zdajko-promo-theme', theme); } catch { /* The current page still uses the selected theme. */ }
    themeLabel();
});

for (const duration of document.querySelectorAll('[data-duration]')) {
    const days = duration.form.querySelector('[data-days-label] input');
    const sync = () => {
        days.disabled = duration.value === 'lifetime';
        days.required = !days.disabled;
    };
    duration.addEventListener('change', sync);
    sync();
}

const codes = document.querySelector('#issued-codes');
const exportStatus = document.querySelector('#export-status');

document.querySelector('#copy-codes')?.addEventListener('click', async () => {
    try {
        await navigator.clipboard.writeText(codes.value);
        exportStatus.textContent = 'Kody skopiowane do schowka.';
    } catch {
        codes.select();
        exportStatus.textContent = 'Kody zaznaczono. Skopiuj je poleceniem systemowym.';
    }
});

document.querySelector('#export-codes')?.addEventListener('click', () => {
    const rows = codes.value.split('\n').filter(Boolean);
    const file = new Blob(['code\r\n', rows.join('\r\n'), '\r\n'], { type: 'text/csv;charset=utf-8' });
    const target = URL.createObjectURL(file);
    const link = document.createElement('a');
    link.href = target;
    link.download = 'zdajko-kody-premium.csv';
    link.click();
    setTimeout(() => URL.revokeObjectURL(target), 250);
    exportStatus.textContent = 'Przygotowano plik CSV.';
});

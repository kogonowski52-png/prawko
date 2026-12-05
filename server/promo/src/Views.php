<?php

declare(strict_types=1);

namespace Zdajko\Promo;

function e(string|int|null $value): string
{
    return htmlspecialchars((string) $value, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
}

function linkTo(string $view, array $parameters = []): string
{
    return '?' . http_build_query(['view' => $view] + $parameters);
}

function dateLabel(?int $timestamp, string $empty = '—'): string
{
    return $timestamp === null ? $empty : date('d.m.Y · H:i', $timestamp);
}

function termLabel(?int $days): string
{
    return $days === null ? 'Bezterminowy' : ($days === 1 ? '1 dzień' : "$days dni");
}

function hidden(string $name, string|int $value): void
{
    ?><input type="hidden" name="<?= e($name) ?>" value="<?= e($value) ?>"><?php
}

function formFields(string $action, string $csrf): void
{
    hidden('action', $action);
    hidden('csrf', $csrf);
}

function pageStart(string $title): void
{
    ?><!doctype html>
<html lang="pl">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title><?= e($title) ?> · Zdajko</title>
  <script src="assets/theme.js"></script>
  <link rel="stylesheet" href="assets/admin.css">
  <script src="assets/admin.js" defer></script>
</head>
<body><?php
}

function notice(?string $message, bool $error = false): void
{
    if ($message !== null) {
        ?><p class="notice <?= $error ? 'notice-error' : '' ?>" role="<?= $error ? 'alert' : 'status' ?>"><?= e($message) ?></p><?php
    }
}

function loginPage(string $csrf, ?string $problem): void
{
    pageStart('Logowanie do panelu');
    ?><main class="login-layout">
  <section class="login-card">
    <div class="brand"><span class="brand-mark" aria-hidden="true">Z</span><strong>Zdajko</strong></div>
    <h1>Panel promocji</h1>
    <p class="subtle">Zaloguj się, aby zarządzać kampaniami i dostępem Premium.</p>
    <?php notice($problem, true); ?>
    <form method="post" class="stack">
      <?php formFields('login', $csrf); ?>
      <label>Login<input name="username" autocomplete="username" maxlength="48" required></label>
      <label>Hasło<input type="password" name="password" autocomplete="current-password" maxlength="128" required></label>
      <button type="submit" class="primary">Zaloguj się</button>
    </form>
  </section>
</main></body></html><?php
}

function panelStart(string $title, string $path, string $username, string $csrf): void
{
    pageStart($title);
    $links = ['dashboard' => 'Przegląd', 'generate' => 'Generator', 'codes' => 'Kody',
        'campaigns' => 'Kampanie', 'access' => 'Uprawnienia', 'audit' => 'Dziennik'];
    ?><a class="skip" href="#content">Przejdź do treści</a>
<div class="shell">
  <aside class="sidebar">
    <a class="brand" href="<?= e(linkTo('dashboard')) ?>"><span class="brand-mark" aria-hidden="true">Z</span><strong>Zdajko</strong></a>
    <nav aria-label="Panel promocji"><?php foreach ($links as $target => $label) {
        $current = $target === $path || $target === 'codes' && $path === 'history';
        ?><a href="<?= e(linkTo($target)) ?>"<?= $current ? ' aria-current="page"' : '' ?>><?= e($label) ?></a><?php
    } ?></nav>
    <footer>
      <span class="operator"><?= e($username) ?></span>
      <button type="button" class="button secondary" id="theme" aria-pressed="false">Ciemny motyw</button>
      <form method="post"><?php formFields('logout', $csrf); ?><button type="submit" class="button secondary">Wyloguj się</button></form>
    </footer>
  </aside>
  <main id="content">
    <header class="page-header"><h1><?= e($title) ?></h1></header><?php
}

function panelEnd(): void
{
    ?></main></div></body></html><?php
}

function dashboardView(array $metrics, array $campaigns): void
{
    $titles = [
        'generated' => 'Wygenerowane kody', 'activeCodes' => 'Aktywne kody', 'used' => 'Użyte kody',
        'activeUsers' => 'Użytkownicy z dostępem', 'expired' => 'Wygasłe uprawnienia',
        'today' => 'Aktywacje dzisiaj', 'week' => 'Ostatnie 7 dni', 'month' => 'Ostatnie 30 dni',
    ];
    $maximum = max(1, max($metrics['series']));
    ?><div class="metric-grid"><?php foreach ($titles as $key => $title) { ?>
      <div class="card metric"><span><?= e($title) ?></span><strong><?= e($metrics[$key]) ?></strong></div>
    <?php } ?></div>
    <section class="card chart-card">
      <div class="section-header"><div><h2>Aktywacje w czasie</h2><p class="subtle">Ostatnie 30 dni · czas polski</p></div></div>
      <div class="chart-scroll">
        <div class="chart"><?php foreach ($metrics['series'] as $date => $value) { ?>
            <div class="chart-day" title="<?= e("$date · $value") ?>"><progress value="<?= e($value) ?>" max="<?= e($maximum) ?>" aria-label="<?= e("Aktywacje $date") ?>"><?= e($value) ?></progress><span><?= e($date) ?></span></div>
        <?php } ?></div>
      </div>
    </section>
    <section class="card">
      <div class="section-header"><div><h2>Skuteczność kampanii</h2><p class="subtle">Płatne przejścia po zakończeniu promocji</p></div><a class="button secondary" href="<?= e(linkTo('campaigns')) ?>">Kampanie</a></div>
      <?php campaignTable($campaigns); ?>
    </section><?php
}

function campaignTable(array $campaigns, ?string $csrf = null): void
{
    if (!$campaigns) { ?><p class="empty">Brak kampanii.</p><?php return; }
    ?><div class="table-wrap"><table>
      <thead><tr><th scope="col">Kampania</th><th scope="col">Kody</th><th scope="col">Aktywacje</th><th scope="col">Użytkownicy</th><th scope="col">Płatne przejścia</th><th scope="col">Konwersja</th><?php if ($csrf !== null) { ?><th scope="col">Operacje</th><?php } ?></tr></thead>
      <tbody><?php foreach ($campaigns as $row) {
          $rate = $row['users'] ? number_format($row['paid'] * 100 / $row['users'], 1, ',', '') . '%' : '—'; ?>
        <tr><th scope="row"><?= e($row['name']) ?><?php if ($row['archived_at'] !== null) { ?><small>Archiwum</small><?php } ?></th>
          <td><?= e($row['generated']) ?></td><td><?= e($row['activations']) ?></td><td><?= e($row['users']) ?></td>
          <td><?= e($row['paid']) ?></td><td><?= e($rate) ?></td>
          <?php if ($csrf !== null) { ?><td><?php if ($row['archived_at'] === null) { ?>
            <form method="post"><?php formFields('archive', $csrf); hidden('campaignId', $row['id']); ?><button type="submit" class="secondary">Archiwizuj</button></form>
          <?php } ?></td><?php } ?></tr>
      <?php } ?></tbody>
    </table></div><?php
}

function campaignView(array $campaigns, string $csrf): void
{
    ?><section class="card">
      <h2>Nowa kampania</h2>
      <form method="post" class="inline"><?php formFields('campaign', $csrf); ?>
        <label>Nazwa kampanii<input name="campaign" maxlength="100" required placeholder="Np. Kursanci grudniowi"></label>
        <button type="submit" class="primary">Dodaj kampanię</button>
      </form>
    </section><section class="card"><h2>Twoje kampanie</h2><?php campaignTable($campaigns, $csrf); ?></section><?php
}

function durationControls(): void
{
    ?><label>Rodzaj dostępu<select name="duration" data-duration>
        <option value="days">Na określony czas</option><option value="lifetime">Bezterminowy</option>
      </select></label>
      <label data-days-label>Liczba dni<input name="days" type="number" min="1" value="30" list="durations" required></label>
      <datalist id="durations"><?php foreach ([1, 3, 7, 14, 30, 60, 90, 180, 365] as $days) { ?>
        <option value="<?= e($days) ?>"></option><?php } ?>
      </datalist><?php
}

function generatorView(array $campaigns, string $csrf, array $generated): void
{
    if ($generated) { ?>
      <section class="card success-card">
        <div class="section-header">
          <div><h2><?= e(count($generated)) ?> · nowe kody</h2><p class="subtle">Zapisz je teraz. Pełne kody są dostępne tylko po wygenerowaniu.</p></div>
          <div class="actions"><button type="button" id="copy-codes" class="secondary">Kopiuj</button><button type="button" id="export-codes" class="primary">Pobierz CSV</button></div>
        </div>
        <label>Nowe kody<textarea id="issued-codes" rows="8" readonly spellcheck="false"><?= e(implode("\n", $generated)) ?></textarea></label>
        <p id="export-status" role="status" class="subtle"></p>
      </section>
    <?php }
    $active = array_filter($campaigns, fn (array $row) => $row['archived_at'] === null);
    if (!$active) { ?><section class="card"><p>Utwórz kampanię, żeby wygenerować kody.</p><a class="button primary" href="<?= e(linkTo('campaigns')) ?>">Dodaj kampanię</a></section><?php return; }
    ?><section class="card form-card">
      <h2>Parametry kodów</h2>
      <form method="post" class="stack"><?php formFields('generate', $csrf); ?>
        <div class="form-grid">
          <label>Kampania<select name="campaignId" required><?php foreach ($active as $entry) { ?><option value="<?= e($entry['id']) ?>"><?= e($entry['name']) ?></option><?php } ?></select></label>
          <label>Liczba kodów<input type="number" name="quantity" min="1" max="1000" value="1" list="quantities" required></label>
          <datalist id="quantities"><option value="1"><option value="10"><option value="100"><option value="1000"></datalist>
          <label>Własny kod<input name="code" maxlength="64" spellcheck="false" placeholder="Puste pole generuje losowe kody"></label>
          <label>Limit aktywacji na kod<input name="activationLimit" type="number" min="1" value="1" placeholder="Puste pole oznacza brak limitu"></label>
          <?php durationControls(); ?>
          <label>Początek promocji<input name="startsAt" type="datetime-local"></label>
          <label>Koniec promocji<input name="endsAt" type="datetime-local"></label>
        </div>
        <p class="subtle">Daty promocji podaj w czasie polskim. Każde konto użyje danego kodu raz.</p>
        <label>Notatka<textarea name="note" maxlength="500" rows="2"></textarea></label>
        <button type="submit" class="primary align-start">Wygeneruj kody</button>
      </form>
    </section><?php
}

function pageNav(int $page, bool $more, string $view, array $parameters = []): void
{
    if ($page === 1 && !$more) return;
    ?><nav class="pagination" aria-label="Strony wyników">
      <?php if ($page > 1) { ?><a class="button secondary" href="<?= e(linkTo($view, $parameters + ['page' => $page - 1])) ?>">Poprzednia</a><?php } ?>
      <span>Strona <?= e($page) ?></span>
      <?php if ($more) { ?><a class="button secondary" href="<?= e(linkTo($view, $parameters + ['page' => $page + 1])) ?>">Następna</a><?php } ?>
    </nav><?php
}

function codesView(array $rows, string $search, string $status, string $csrf, int $now, int $page): void
{
    $states = ['' => 'Wszystkie', 'active' => 'Aktywne', 'disabled' => 'Wyłączone i archiwalne',
        'scheduled' => 'Zaplanowane', 'expired' => 'Wygasłe', 'exhausted' => 'Wyczerpane'];
    ?><section class="card">
      <form method="get" class="inline filters"><?php hidden('view', 'codes'); ?>
        <label>Szukaj<input name="q" value="<?= e($search) ?>" maxlength="100" placeholder="ID, maska lub kampania"></label>
        <label>Status<select name="status"><?php foreach ($states as $key => $label) { ?><option value="<?= e($key) ?>"<?= $key === $status ? ' selected' : '' ?>><?= e($label) ?></option><?php } ?></select></label>
        <button type="submit" class="secondary">Filtruj</button>
        <a class="button primary" href="<?= e(linkTo('generate')) ?>">Wygeneruj kody</a>
      </form>
    </section>
    <section class="card">
      <?php if (!$rows) { ?><p class="empty">Brak pasujących kodów.</p><?php } else { ?>
      <div class="table-wrap"><table>
        <thead><tr><th scope="col">Kod</th><th scope="col">Kampania</th><th scope="col">Dostęp</th><th scope="col">Aktywacje</th><th scope="col">Utworzono</th><th scope="col">Koniec promocji</th><th scope="col">Status</th><th scope="col">Operacje</th></tr></thead>
        <tbody><?php foreach (array_slice($rows, 0, 50) as $row) { $label = codeStatus($row, $now); ?>
          <tr>
            <th scope="row"><a href="<?= e(linkTo('history', ['id' => $row['id']])) ?>"><?= e($row['masked']) ?></a><small class="identifier"><?= e($row['id']) ?></small></th>
            <td><?= e($row['name']) ?></td><td><?= e(termLabel($row['days'])) ?></td><td><?= e($row['activation_count']) ?> / <?= e($row['activation_limit'] ?? '∞') ?></td>
            <td><?= e(dateLabel($row['created_at'])) ?></td><td><?= e(dateLabel($row['ends_at'], 'Bez daty')) ?></td>
            <td><span class="status<?= $label === 'Aktywny' ? ' status-active' : '' ?>"><?= e($label) ?></span></td>
            <td><details><summary>Opcje</summary><div class="stack compact">
              <a href="<?= e(linkTo('history', ['id' => $row['id']])) ?>">Historia aktywacji</a>
              <form method="post"><?php formFields('toggle', $csrf); hidden('id', $row['id']); hidden('active', $row['active'] ? 0 : 1); ?>
                <button type="submit" class="secondary"><?= $row['active'] ? 'Wyłącz' : 'Włącz' ?></button></form>
              <form method="post" class="stack compact"><?php formFields('limit', $csrf); hidden('id', $row['id']); ?>
                <label>Nowy limit<input name="activationLimit" type="number" min="<?= e(max(1, $row['activation_count'])) ?>" value="<?= e($row['activation_limit']) ?>" placeholder="Bez limitu"></label>
                <button type="submit" class="secondary">Zapisz limit</button></form>
            </div></details></td>
          </tr>
        <?php } ?></tbody>
      </table></div><?php } ?>
      <?php pageNav($page, count($rows) > 50, 'codes', ['q' => $search, 'status' => $status]); ?>
    </section><?php
}

function historyView(?array $code, array $history, int $page): void
{
    if ($code === null) { ?><p class="notice">Kod jest niedostępny.</p><?php return; }
    ?><section class="card">
      <div class="section-header"><div><h2><?= e($code['masked']) ?> · <?= e($code['name']) ?></h2><p class="subtle identifier"><?= e($code['id']) ?></p></div>
        <a class="button secondary" href="<?= e(linkTo('codes')) ?>">Wróć do kodów</a></div>
      <?php if ($code['note'] !== '') { ?><p><?= e($code['note']) ?></p><?php } ?>
      <?php if (!$history) { ?><p class="empty">Brak aktywacji tego kodu.</p><?php } else { ?>
      <div class="table-wrap"><table>
        <thead><tr><th scope="col">Konto</th><th scope="col">Użyto</th><th scope="col">Dostęp od</th><th scope="col">Dostęp do</th><th scope="col">Unieważniono</th></tr></thead>
        <tbody><?php foreach (array_slice($history, 0, 50) as $row) { ?>
          <tr><th scope="row" class="identifier"><a href="<?= e(linkTo('access', ['account' => $row['account_id']])) ?>"><?= e($row['account_id']) ?></a></th>
            <td><?= e(dateLabel($row['created_at'])) ?></td><td><?= e(dateLabel($row['starts_at'])) ?></td><td><?= e(dateLabel($row['ends_at'], 'Bezterminowy')) ?></td><td><?= e(dateLabel($row['revoked_at'])) ?></td></tr>
        <?php } ?></tbody>
      </table></div><?php } ?>
      <?php pageNav($page, count($history) > 50, 'history', ['id' => $code['id']]); ?>
    </section><?php
}

function accessView(string $account, bool $known, array $grants, string $csrf, int $page, int $now): void
{
    ?><section class="card">
      <form method="get" class="inline"><?php hidden('view', 'access'); ?>
        <label>Identyfikator konta<input name="account" value="<?= e($account) ?>" maxlength="22" required placeholder="Identyfikator z ustawień Zdajko"></label>
        <button type="submit" class="secondary">Szukaj</button>
      </form>
      <?php if ($account !== '' && !$known) { ?><p class="empty">Konto jest niedostępne.</p><?php } ?>
    </section><?php
    if (!$known) return; ?>
    <section class="card form-card">
      <h2>Przyznaj lub przedłuż Premium</h2>
      <form method="post" class="stack"><?php formFields('grant', $csrf); hidden('account', $account); ?>
        <div class="form-grid"><?php durationControls(); ?></div>
        <label>Notatka<textarea name="note" maxlength="500" rows="2"></textarea></label>
        <button type="submit" class="primary align-start">Przyznaj dostęp</button>
      </form>
    </section>
    <section class="card"><h2>Uprawnienia promocyjne</h2>
      <?php if (!$grants) { ?><p class="empty">Brak uprawnień promocyjnych tego konta.</p><?php } else { ?>
      <div class="table-wrap"><table>
        <thead><tr><th scope="col">Źródło</th><th scope="col">Okres</th><th scope="col">Rozpoczęcie</th><th scope="col">Koniec</th><th scope="col">Status</th><th scope="col">Operacje</th></tr></thead>
        <tbody><?php foreach (array_slice($grants, 0, 50) as $row) {
            $label = match (true) {
                $row['revoked_at'] !== null => 'Unieważniony',
                $row['starts_at'] > $now => 'Zaplanowany',
                $row['ends_at'] !== null && $row['ends_at'] <= $now => 'Wygasły',
                default => 'Aktywny',
            }; ?>
          <tr><th scope="row"><?= e($row['masked'] === null ? 'Administrator' : $row['name'] . ' · ' . $row['masked']) ?>
            <?php if ($row['note'] !== '') { ?><small><?= e($row['note']) ?></small><?php } ?></th>
            <td><?= e(termLabel($row['days'])) ?></td><td><?= e(dateLabel($row['starts_at'])) ?></td><td><?= e(dateLabel($row['ends_at'], 'Bezterminowy')) ?></td>
            <td><span class="status<?= $label === 'Aktywny' ? ' status-active' : '' ?>"><?= e($label) ?></span></td><td>
            <?php if ($row['revoked_at'] === null && ($row['ends_at'] === null || $row['ends_at'] > $now)) { ?>
              <details><summary>Unieważnij</summary><form method="post" class="stack compact">
                <?php formFields('revoke', $csrf); hidden('id', $row['id']); ?>
                <label>Powód<textarea name="reason" maxlength="500" required></textarea></label>
                <label class="check"><input type="checkbox" name="confirmed" value="1" required>Potwierdzam unieważnienie</label>
                <button type="submit" class="danger">Unieważnij dostęp</button>
              </form></details>
            <?php } ?></td></tr>
        <?php } ?></tbody>
      </table></div><?php } ?>
      <?php pageNav($page, count($grants) > 50, 'access', ['account' => $account]); ?>
    </section><?php
}

function journalView(array $rows, int $page): void
{
    ?><section class="card">
      <?php if (!$rows) { ?><p class="empty">Brak zapisanych operacji.</p><?php } else { ?>
      <div class="table-wrap"><table>
        <thead><tr><th scope="col">Czas</th><th scope="col">Operator</th><th scope="col">Operacja</th><th scope="col">Identyfikator</th><th scope="col">Szczegóły</th></tr></thead>
        <tbody><?php foreach (array_slice($rows, 0, 50) as $row) { ?>
          <tr><td><?= e(dateLabel($row['created_at'])) ?></td><td><?= e($row['username']) ?></td>
            <th scope="row"><?= e($row['action']) ?></th><td class="identifier"><?= e($row['target']) ?></td><td><?= e($row['detail']) ?></td></tr>
        <?php } ?></tbody>
      </table></div><?php } ?>
      <?php pageNav($page, count($rows) > 50, 'audit'); ?>
    </section><?php
}

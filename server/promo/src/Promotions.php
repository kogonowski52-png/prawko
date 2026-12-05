<?php

declare(strict_types=1);

namespace Zdajko\Promo;

use InvalidArgumentException;
use OpenSSLAsymmetricKey;

final class Promotions
{
    public function __construct(private Store $store, private string $hashKey) {}

    /** A random device credential is sent only over HTTPS. The database never receives the raw credential. */
    public function dispatch(array $input, string $credential, string $peer, int $now, ?OpenSSLAsymmetricKey $playKey = null): array
    {
        $device = hmac($this->hashKey, 'credential', $credential);
        $installation = hmac($this->hashKey, 'installation', $input['installation']);
        return $this->store->transaction(function () use ($input, $device, $installation, $peer, $now, $playKey): array {
            $known = $this->store->row('SELECT * FROM devices WHERE credential_hash = ?', [$device]);
            if ($known !== null && !hash_equals($known['installation_hash'], $installation)) {
                return ['result' => 'UNAUTHORIZED'];
            }

            $account = $known['account_id'] ?? null;
            $action = $input['action'];
            if ($action === 'restore') {
                return $this->restore($input['key'], $device, $installation, $account, $peer, $now);
            }
            if ($account === null) {
                if ($action !== 'register' && $action !== 'redeem' && $action !== 'recovery') {
                    return ['result' => 'ACCOUNT_NOT_FOUND'];
                }
                $limit = [['ip:' . $peer, 30], ['install:' . $installation, 6]];
                if (!consumeBudget($this->store, $this->hashKey, 'register', $limit, $now, 900)) {
                    return ['result' => 'RATE_LIMITED'];
                }
                if ($this->store->value('SELECT 1 FROM devices WHERE installation_hash = ?', [$installation])) {
                    return ['result' => 'UNAUTHORIZED'];
                }
                $account = base64Url(random_bytes(16));
                $this->store->query('INSERT INTO accounts (id, created_at) VALUES (?, ?)', [$account, $now]);
                $this->store->query('INSERT INTO devices VALUES (?, ?, ?, ?)', [$device, $installation, $account, $now]);
            }

            $limit = [['ip:' . $peer, 240], ['account:' . $account, 60]];
            if (!consumeBudget($this->store, $this->hashKey, 'api', $limit, $now, 60)) {
                return ['result' => 'RATE_LIMITED'];
            }
            $result = match ($action) {
                'register', 'status' => 'OK',
                'redeem' => $this->redeem($account, $peer, $input['value'], $input['requestId'], $now),
                'recovery' => $this->rotateRecovery($account, $input['key'], $input['requestId'], $peer, $now),
                'conversion' => $this->attribute($account, $input, $playKey, $now),
            };
            return ['result' => $result, 'account' => $account] + $this->access($account, $now);
        });
    }

    private function restore(string $key, string $device, string $installation, ?string $previous, string $peer, int $now): array
    {
        $limit = [['ip:' . $peer, 24], ['install:' . $installation, 6]];
        if (!consumeBudget($this->store, $this->hashKey, 'restore', $limit, $now, 900)) {
            return ['result' => 'RATE_LIMITED'];
        }
        $account = $this->store->value('SELECT id FROM accounts WHERE recovery_hash = ?', [hmac($this->hashKey, 'recovery', $key)]);
        if ($account === false) return ['result' => 'RECOVERY_INVALID'];
        if ($previous !== null && $previous !== $account) {
            $alreadyLinked = $this->store->value('SELECT recovery_hash FROM accounts WHERE id = ?', [$previous]);
            if ($alreadyLinked !== null || $this->store->value('SELECT 1 FROM grants WHERE account_id = ? LIMIT 1', [$previous])) {
                return ['result' => 'ACCOUNT_IN_USE'];
            }
            $this->store->query('UPDATE devices SET account_id = ? WHERE credential_hash = ?', [$account, $device]);
        } elseif ($previous === null) {
            if ($this->store->value('SELECT 1 FROM devices WHERE installation_hash = ?', [$installation])) {
                return ['result' => 'UNAUTHORIZED'];
            }
            $this->store->query('INSERT INTO devices VALUES (?, ?, ?, ?)', [$device, $installation, $account, $now]);
        }
        return ['result' => 'RESTORED', 'account' => $account] + $this->access($account, $now);
    }

    private function rotateRecovery(string $account, string $key, string $requestId, string $peer, int $now): string
    {
        $digest = hmac($this->hashKey, 'recovery', $key);
        $old = $this->store->value(
            'SELECT digest FROM recovery_changes WHERE account_id = ? AND request_id = ?', [$account, $requestId],
        );
        $current = $this->store->value('SELECT recovery_hash FROM accounts WHERE id = ?', [$account]);
        if ($old !== false) {
            return $digest === $old && $old === $current ? 'RECOVERY_SET' : 'REQUEST_CONFLICT';
        }
        $limits = [['account:' . $account, 5], ['ip:' . $peer, 40]];
        if (!consumeBudget($this->store, $this->hashKey, 'recovery', $limits, $now, 900)) return 'RATE_LIMITED';
        if ($this->store->value('SELECT 1 FROM accounts WHERE id != ? AND recovery_hash = ?', [$account, $digest])) {
            return 'REQUEST_CONFLICT';
        }
        $this->store->query('UPDATE accounts SET recovery_hash = ? WHERE id = ?', [$digest, $account]);
        $this->store->query('DELETE FROM recovery_changes WHERE created_at <= ?', [$now - 7 * SECONDS_PER_DAY]);
        $this->store->query('INSERT INTO recovery_changes VALUES (?, ?, ?, ?)', [$account, $requestId, $digest, $now]);
        return 'RECOVERY_SET';
    }

    private function redeem(string $account, string $peer, string $input, string $requestId, int $now): string
    {
        try {
            $digest = hmac($this->hashKey, 'code', normalizeCode($input));
        } catch (InvalidArgumentException) {
            $digest = null;
        }
        $previousRequest = $this->store->value(
            'SELECT c.digest FROM redemptions r JOIN codes c ON c.id = r.code_id WHERE r.account_id = ? AND r.request_id = ?',
            [$account, $requestId],
        );
        if ($previousRequest !== false) {
            return $previousRequest === $digest ? 'ACTIVATED' : 'REQUEST_CONFLICT';
        }

        $limits = [['account:' . $account, 6], ['ip:' . $peer, 45], ['all', 3000]];
        if (!consumeBudget($this->store, $this->hashKey, 'redeem', $limits, $now, 900)) return 'RATE_LIMITED';
        $code = $digest === null ? null : $this->store->row(
            'SELECT c.*, p.archived_at FROM codes c JOIN campaigns p ON p.id = c.campaign_id WHERE c.digest = ?', [$digest],
        );
        if ($code === null) return 'INVALID_CODE';
        if ($this->store->value('SELECT 1 FROM redemptions WHERE code_id = ? AND account_id = ?', [$code['id'], $account])) {
            return 'ALREADY_ACTIVATED';
        }
        if (!$code['active'] || $code['archived_at'] !== null) return 'DISABLED_CODE';
        if ($code['starts_at'] !== null && $now < $code['starts_at']) return 'NOT_STARTED';
        if ($code['ends_at'] !== null && $now >= $code['ends_at']) return 'EXPIRED_CODE';
        if ($code['activation_limit'] !== null && $code['activation_count'] >= $code['activation_limit']) {
            return $code['activation_limit'] === 1 ? 'ALREADY_USED' : 'LIMIT_REACHED';
        }
        $grant = $this->addGrant($account, $code['days'], $now, code: $code['id']);
        if ($grant === null) return 'ALREADY_LIFETIME';
        $this->store->query('INSERT INTO redemptions VALUES (?, ?, ?, ?, ?)', [$code['id'], $account, $grant, $requestId, $now]);
        $this->store->query('UPDATE codes SET activation_count = activation_count + 1 WHERE id = ?', [$code['id']]);
        return 'ACTIVATED';
    }

    /** Must be called under the write lock. Each grant owns its period, including after a revocation. */
    public function addGrant(string $account, ?int $days, int $now, ?string $code = null, ?int $administrator = null, string $note = ''): ?string
    {
        if ($this->store->value(
            'SELECT 1 FROM grants WHERE account_id = ? AND revoked_at IS NULL AND ends_at IS NULL LIMIT 1', [$account],
        )) return null;
        $tail = $days === null ? $now : $this->store->value(
            'SELECT COALESCE(MAX(ends_at), ?) FROM grants WHERE account_id = ? AND revoked_at IS NULL AND ends_at > ?',
            [$now, $account, $now],
        );
        $grant = base64Url(random_bytes(16));
        $this->store->query(
            'INSERT INTO grants (id, account_id, code_id, admin_id, activated_at, starts_at, ends_at, days, note) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)',
            [$grant, $account, $code, $administrator, $now, $tail, $days === null ? null : periodEnd($tail, $days), $days, $note],
        );
        return $grant;
    }

    /** Must be called under the write lock. Future periods are resequenced without removing earned time. */
    public function revokeGrant(string $id, int $administrator, int $now): string
    {
        $grant = $this->store->row('SELECT * FROM grants WHERE id = ? AND revoked_at IS NULL', [$id]);
        if ($grant === null) throw new InvalidArgumentException('Dostęp już unieważniono lub nie istnieje.');
        $this->store->query('UPDATE grants SET revoked_at = ?, revoked_by = ? WHERE id = ?', [$now, $administrator, $id]);
        $account = $grant['account_id'];
        $tail = $this->store->value(
            'SELECT COALESCE(MAX(ends_at), ?) FROM grants WHERE account_id = ? AND revoked_at IS NULL AND starts_at <= ? AND ends_at > ?',
            [$now, $account, $now, $now],
        );
        $future = $this->store->query(
            'SELECT id, days FROM grants WHERE account_id = ? AND revoked_at IS NULL AND starts_at > ? ORDER BY starts_at, activated_at, id',
            [$account, $now],
        )->fetchAll();
        foreach ($future as $next) {
            $end = periodEnd($tail, $next['days']);
            $this->store->query('UPDATE grants SET starts_at = ?, ends_at = ? WHERE id = ?', [$tail, $end, $next['id']]);
            $tail = $end;
        }
        return $account;
    }

    public function access(string $account, int $now): array
    {
        $intervals = $this->store->query(
            'SELECT starts_at, ends_at, admin_id FROM grants WHERE account_id = ? AND revoked_at IS NULL AND (ends_at IS NULL OR ends_at > ?) ORDER BY starts_at, ends_at',
            [$account, $now],
        )->fetchAll();
        $until = $now;
        $lifetime = null;
        foreach ($intervals as $interval) {
            if ($interval['starts_at'] > $until) break;
            if ($interval['ends_at'] === null) {
                $lifetime = $interval['admin_id'] === null ? 'CODE' : 'ADMIN';
                continue;
            }
            $until = max($until, $interval['ends_at']);
        }
        $valid = $lifetime !== null || $until > $now;
        $history = $this->store->row('SELECT recovery_hash FROM accounts WHERE id = ?', [$account]);
        $expired = !$valid && $this->store->value(
            'SELECT 1 FROM grants WHERE account_id = ? AND revoked_at IS NULL AND ends_at <= ? LIMIT 1', [$account, $now],
        );
        return [
            'access' => $valid ? 'ACTIVE' : ($expired ? 'EXPIRED' : 'FREE'),
            'until' => $valid && $lifetime === null ? $until : null,
            'timedUntil' => $until > $now ? $until : null,
            'lifetimeSource' => $lifetime,
            'recoverySet' => ($history['recovery_hash'] ?? null) !== null,
        ];
    }

    private function attribute(string $account, array $input, ?OpenSSLAsymmetricKey $playKey, int $now): string
    {
        if ($playKey === null) return 'CONVERSION_UNAVAILABLE';
        try {
            $claims = decodeClaims($input['playProof'], $playKey);
        } catch (\InvalidArgumentException|\JsonException) {
            return 'INVALID_PLAY_PROOF';
        }
        $paidAt = $claims['purchaseStartedAt'] ?? null;
        $issued = $claims['issuedAt'] ?? null;
        $digest = $claims['tokenHash'] ?? '';
        if (($claims['v'] ?? null) !== 2 || ($claims['productId'] ?? null) !== 'zdajko_premium'
            || ($claims['packageName'] ?? null) !== 'pl.prawko.app' || ($claims['status'] ?? null) !== 'ENTITLED'
            || ($claims['installation'] ?? null) !== $input['installation']
            || !is_int($paidAt) || $paidAt <= 0 || !is_int($issued) || !is_int($claims['expiresAt'] ?? null)
            || $paidAt > $issued || $issued > $now + 60 || $claims['expiresAt'] <= $now
            || !is_string($digest) || !preg_match('/\A[a-f0-9]{64}\z/', $digest)) {
            return 'INVALID_PLAY_PROOF';
        }
        if ($this->store->value(
            'SELECT 1 FROM grants WHERE account_id = ? AND revoked_at IS NULL AND starts_at <= ? AND (ends_at IS NULL OR ends_at > ?)',
            [$account, $paidAt, $paidAt],
        )) return 'NO_ATTRIBUTION';

        $promo = $this->store->row(
            'SELECT code_id FROM grants WHERE account_id = ? AND revoked_at IS NULL AND code_id IS NOT NULL AND ends_at <= ?
             AND ends_at >= ? ORDER BY ends_at DESC LIMIT 1',
            [$account, $paidAt, $paidAt - 30 * SECONDS_PER_DAY],
        );
        if ($promo === null) return 'NO_ATTRIBUTION';
        $this->store->query('INSERT OR IGNORE INTO conversions VALUES (?, ?, ?, ?, ?)', [$account, $promo['code_id'], $digest, $paidAt, $now]);
        return 'OK';
    }
}

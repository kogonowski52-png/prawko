<?php

declare(strict_types=1);

if (PHP_SAPI !== 'cli') {
    http_response_code(404);
    exit;
}
require __DIR__ . '/verify.php';

function same(mixed $actual, mixed $expected): void
{
    if ($actual !== $expected) {
        throw new RuntimeException('Unexpected result: ' . json(['actual' => $actual, 'expected' => $expected]));
    }
}

function purchased(): array
{
    return [
        'purchaseStateContext' => ['purchaseState' => 'PURCHASED'],
        'productLineItem' => [[
            'productId' => PRODUCT,
            'productOfferDetails' => [
                'purchaseOptionId' => PURCHASE_OPTION,
                'refundableQuantity' => 1,
                'quantity' => 1,
                'consumptionState' => 'CONSUMPTION_STATE_YET_TO_BE_CONSUMED',
            ],
        ]],
        'acknowledgementState' => 'ACKNOWLEDGEMENT_STATE_PENDING',
    ];
}

function prepaid(string $base, int $until, string $state = 'SUBSCRIPTION_STATE_ACTIVE'): array
{
    return [
        'subscriptionState' => $state,
        'lineItems' => [[
            'productId' => PREPAID_PRODUCT,
            'offerDetails' => ['basePlanId' => $base],
            'prepaidPlan' => [],
            'expiryTime' => gmdate('Y-m-d\TH:i:s\Z', $until),
        ]],
        'acknowledgementState' => 'ACKNOWLEDGEMENT_STATE_PENDING',
    ];
}

$now = 1_800_000_000;
$token = 'SYNTHETIC-token-for-tests';

$tests = [
    'three prepaid plans use the subscription expiry and extension time' => static function () use ($token, $now): void {
        foreach (array_keys(PREPAID_PLANS) as $plan) {
            $data = prepaid($plan, $now + 967);
            $data['lineItems'][0]['prepaidPlan']['allowExtendAfterTime'] = gmdate('Y-m-d\TH:i:s\Z', $now + 273);
            same(classifyPrepaid(200, $data, $token, $now), [
                'ENTITLED', true, ['basePlanId' => $plan, 'paidUntil' => $now + 967, 'extendAfter' => $now + 273],
            ]);
        }
    },
    'campaign attribution uses Google start time only for a new non-test prepaid purchase' => static function () use ($token, $now): void {
        $purchase = prepaid('month', $now + 967);
        $purchase['startTime'] = gmdate('Y-m-d\TH:i:s\Z', $now - 100);
        same(classifyPrepaid(200, $purchase, $token, $now)[2]['purchaseStartedAt'], $now - 100);
        foreach ([['testPurchase' => []], ['linkedPurchaseToken' => 'SYNTHETIC-prior-purchase']] as $excluded) {
            same(isset(classifyPrepaid(200, $purchase + $excluded, $token, $now)[2]['purchaseStartedAt']), false);
        }
        $purchase['startTime'] = 'INVALID';
        [$status, $acknowledge, $term] = classifyPrepaid(200, $purchase, $token, $now);
        same([$status, $acknowledge, isset($term['purchaseStartedAt'])], ['ENTITLED', true, false]);
    },
    'invalid, foreign, recurring, expired and replaced prepaid purchases cannot grant access' => static function () use ($token, $now): void {
        $valid = prepaid('month', $now + 3_000);
        $invalid = [
            prepaid('foreign', $now + 3_000),
            prepaid('month', $now + 3_000, 'SUBSCRIPTION_STATE_PENDING_PURCHASE_CANCELED'),
            $valid + ['packageName' => 'pl.prawko.app.qa'],
            $valid + ['canceledStateContext' => ['replacementCancellation' => []]],
        ];
        $recurring = $valid;
        unset($recurring['lineItems'][0]['prepaidPlan']);
        $recurring['lineItems'][0]['autoRenewingPlan'] = ['autoRenewEnabled' => true];
        $invalid[] = $recurring;
        $wrongProduct = $valid;
        $wrongProduct['lineItems'][0]['productId'] = 'another_product';
        $invalid[] = $wrongProduct;
        foreach ($invalid as $data) same(classifyPrepaid(200, $data, $token, $now), ['REVOKED', false, []]);
        same(classifyPrepaid(200, prepaid('month', $now), $token, $now), ['EXPIRED', false, []]);
        same(classifyPrepaid(410, ['error' => []], $token, $now), ['REVOKED', false, []]);
        $pending = prepaid('month', $now + 3_000, 'SUBSCRIPTION_STATE_PENDING');
        same(classifyPrepaid(200, $pending, $token, $now), ['PENDING', false, []]);
    },
    'prepaid topup is acknowledged once and confirms an acknowledgement race' => static function () use ($token, $now): void {
        $data = prepaid('quarter', $now + 20_000_000);
        $data['linkedPurchaseToken'] = 'SYNTHETIC-prior-purchase';
        $data['lineItems'][] = prepaid('week', $now + 3600)['lineItems'][0];
        $acks = 0;
        $publisher = static function (string $url, ?string $body = null) use (&$data, &$acks, $token): array {
            if ($body === null) {
                same($url, PUBLISHER . '/purchases/subscriptionsv2/tokens/' . $token);
                return [200, $data];
            }
            same($url, PUBLISHER . '/purchases/subscriptions/' . PREPAID_PRODUCT . '/tokens/' . $token . ':acknowledge');
            same($body, '{}');
            $acks++;
            $data['acknowledgementState'] = 'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED';
            return [409, []];
        };
        $expected = ['ENTITLED', ['basePlanId' => 'quarter', 'paidUntil' => $now + 20_000_000]];
        same(checkPrepaid($token, $publisher, $now), $expected);
        same(checkPrepaid($token, $publisher, $now), $expected);
        same($acks, 1);
    },
    'checkout readiness requires the matching prepaid product, period and plan' => static function (): void {
        $product = [
            'packageName' => APP_PACKAGE,
            'productId' => PREPAID_PRODUCT,
            'basePlans' => [[
                'basePlanId' => 'week', 'state' => 'ACTIVE', 'prepaidBasePlanType' => ['billingPeriodDuration' => 'P1W'],
            ]],
        ];
        verifyPrepaidProduct(static function ($url) use ($product): array {
            same($url, PUBLISHER . '/subscriptions/' . PREPAID_PRODUCT);
            return [200, $product];
        });
        $product['basePlans'][0]['prepaidBasePlanType']['billingPeriodDuration'] = 'P1Y';
        try {
            verifyPrepaidProduct(static fn () => [200, $product]);
            throw new LogicException('Non-matching period was accepted');
        } catch (RuntimeException) {
            // An unsupported plan cannot enable checkout.
        }
    },
    'signed v2 receipts cannot grant longer than expiry or the offline verification window' => static function () use ($token, $now): void {
        $key = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_RSA, 'private_key_bits' => 2048]);
        $request = requestData(json(['v' => 2, 'productId' => PREPAID_PRODUCT, 'installation' => str_repeat('I', 43),
            'nonce' => str_repeat('N', 43), 'purchaseToken' => $token]));
        foreach ([$now + 601, $now + 21_000_000] as $until) {
            $receipt = responseProof($request, 'ENTITLED', $key, $now, ['basePlanId' => 'month', 'paidUntil' => $until]);
            $payload = base64_decode(strtr($receipt['payload'], '-_', '+/'), true);
            $sig = base64_decode(strtr($receipt['signature'], '-_', '+/'), true);
            same(openssl_verify($payload, $sig, openssl_pkey_get_details($key)['key'], OPENSSL_ALGO_SHA256), 1);
            $claims = json_decode($payload, true, 16, JSON_THROW_ON_ERROR);
            same($claims['basePlanId'], 'month');
            same($claims['paidUntil'], $until);
            same($claims['expiresAt'], min($until, $now + PREPAID_PROOF_SECONDS));
        }
        try {
            requestData(json(array_replace($request, ['productId' => 'foreign'])));
            throw new LogicException('Foreign product was accepted');
        } catch (InvalidArgumentException) {
            // Other products cannot use the verification endpoint.
        }
    },
    'private SQLite request budget rejects replay and excessive purchase verification' => static function () use ($token, $now): void {
        $db = new SQLite3(':memory:');
        $request = ['installation' => str_repeat('I', 43), 'nonce' => str_repeat('N', 43), 'purchaseToken' => $token];
        checkRequestBudget($db, $request, '127.0.0.1', $now);
        try {
            checkRequestBudget($db, $request, '127.0.0.1', $now);
            throw new LogicException('Replay was accepted');
        } catch (VerificationLimit $error) {
            same($error->getCode(), 409);
        }
        for ($count = 1; $count < 12; $count++) {
            $request['nonce'] = base64Url(hash('sha256', (string) $count, true));
            checkRequestBudget($db, $request, '127.0.0.1', $now);
        }
        $request['nonce'] = str_repeat('P', 43);
        try {
            checkRequestBudget($db, $request, '127.0.0.1', $now);
            throw new LogicException('Request exceeded the budget');
        } catch (VerificationLimit $error) {
            same($error->getCode(), 429);
        }
        checkRequestBudget($db, $request, '127.0.0.1', $now + 60);
    },
    'pending, refunded and canceled purchases' => static function (): void {
        $data = purchased();
        $data['purchaseStateContext']['purchaseState'] = 'PENDING';
        same(classifyPurchase(200, $data), ['PENDING', false]);
        $data['purchaseStateContext']['purchaseState'] = 'CANCELLED';
        same(classifyPurchase(200, $data), ['REVOKED', false]);
        $data = purchased();
        $data['productLineItem'][0]['productOfferDetails']['refundableQuantity'] = 0;
        same(classifyPurchase(200, $data), ['REVOKED', false]);
        same(classifyPurchase(410, ['error' => []]), ['REVOKED', false]);
    },
    'wrong product or purchase option never grants access' => static function (): void {
        $data = purchased();
        $data['productLineItem'][0]['productId'] = 'test-different';
        same(classifyPurchase(200, $data), ['REVOKED', false]);
        $data = purchased();
        $data['productLineItem'][0]['productOfferDetails']['rentOfferDetails'] = [];
        same(classifyPurchase(200, $data), ['REVOKED', false]);
        $data = purchased();
        $data['productLineItem'][0]['productOfferDetails']['consumptionState'] = 'CONSUMPTION_STATE_CONSUMED';
        same(classifyPurchase(200, $data), ['REVOKED', false]);
    },
    'verified acknowledgement and restore are idempotent' => static function (): void {
        $data = purchased();
        $token = 'TEST-token-for-server-fixtures';
        $acknowledgements = 0;
        $lookups = 0;
        $publisher = static function (string $url, ?string $body = null) use (&$data, &$acknowledgements, &$lookups, $token): array {
            if ($body !== null) {
                same($url, PUBLISHER . '/purchases/products/' . PRODUCT . '/tokens/' . $token . ':acknowledge');
                same($body, '{}');
                $acknowledgements++;
                $data['acknowledgementState'] = 'ACKNOWLEDGEMENT_STATE_ACKNOWLEDGED';
                return [204, []];
            }
            $lookups++;
            same($url, PUBLISHER . '/purchases/productsv2/tokens/' . $token);
            return [200, $data];
        };
        same(checkPurchase($token, $publisher), 'ENTITLED');
        same(checkPurchase($token, $publisher), 'ENTITLED');
        same($lookups, 2);
        same($acknowledgements, 1);
    },
    'unacknowledged or unavailable Google responses grant nothing' => static function (): void {
        foreach ([
            static fn (string $url, ?string $body = null) => $body === null ? [200, purchased()] : [503, []],
            static fn (string $url, ?string $body = null) => [403, ['error' => []]],
            static fn (string $url, ?string $body = null) => [404, ['error' => []]],
        ] as $publisher) {
            $failed = false;
            try {
                checkPurchase('TEST-token', $publisher);
            } catch (RuntimeException $error) {
                $failed = true;
            }
            same($failed, true);
        }
    },
    'checkout readiness requires the active lifetime buy option in Google Play' => static function (): void {
        $product = [
            'packageName' => APP_PACKAGE,
            'productId' => PRODUCT,
            'purchaseOptions' => [['purchaseOptionId' => PURCHASE_OPTION, 'state' => 'ACTIVE', 'buyOption' => []]],
        ];
        verifyActiveProduct(static function (string $url) use ($product): array {
            same($url, PUBLISHER . '/oneTimeProducts/' . PRODUCT);
            return [200, $product];
        });
        $failed = false;
        $product['purchaseOptions'][0]['state'] = 'DRAFT';
        try {
            verifyActiveProduct(static fn (string $url) => [200, $product]);
        } catch (RuntimeException $error) {
            $failed = true;
        }
        same($failed, true);
    },
    'proof binds the installation, token hash and challenge and verifies cryptographically' => static function (): void {
        $key = openssl_pkey_new(['private_key_type' => OPENSSL_KEYTYPE_RSA, 'private_key_bits' => 2048]);
        $request = ['installation' => str_repeat('I', 43), 'nonce' => str_repeat('N', 43), 'purchaseToken' => 'TEST-not-a-real-Play-token'];
        $request = requestData(json($request));
        $proof = responseProof($request, 'ENTITLED', $key, 1_800_000_000);
        $decode = static fn (string $value): string => base64_decode(strtr($value, '-_', '+/'), true);
        $payload = $decode($proof['payload']);
        $claims = json_decode($payload, true, 16, JSON_THROW_ON_ERROR);
        same($claims['packageName'], APP_PACKAGE);
        same($claims['productId'], PRODUCT);
        same($claims['installation'], $request['installation']);
        same($claims['nonce'], $request['nonce']);
        same($claims['tokenHash'], hash('sha256', $request['purchaseToken']));
        same($claims['expiresAt'] - $claims['issuedAt'], ENTITLEMENT_SECONDS);
        $public = openssl_pkey_get_details($key)['key'];
        $signature = $decode($proof['signature']);
        same(openssl_verify($payload, $signature, $public, OPENSSL_ALGO_SHA256), 1);
        same(openssl_verify($payload . ' ', $signature, $public, OPENSSL_ALGO_SHA256), 0);
        $failed = false;
        try {
            requestData(json(array_replace($request, ['installation' => 'invalid'])));
        } catch (InvalidArgumentException $error) {
            $failed = true;
        }
        same($failed, true);
    },
];

foreach ($tests as $name => $test) {
    $test();
    echo 'OK ', $name, PHP_EOL;
}
echo count($tests), ' PHP tests passed', PHP_EOL;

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

$tests = [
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

<?php
declare(strict_types=1);

const REC_A = '000000000000000000000000000000aa';
const REC_B = '000000000000000000000000000000bb';

test('garden: only the right secret opens it, and the answer does not say what was wrong', function () {
    $g = garden();
    [$status, $body] = call('GET', '/v1/sync/garden', $g['token']);
    assertSame(200, $status);
    assertSame('active', $body['subscription']['state']);
    $wrong = substr($g['token'], 0, -1) . (str_ends_with($g['token'], '0') ? '1' : '0');
    foreach ([$wrong, newToken(), 'x', null] as $token) {
        assertSame([401, ['error' => 'unknown_garden']], call('GET', '/v1/sync/garden', $token));
    }
    // Making it again finds it, and somebody else cannot make it theirs.
    assertSame($body, call('PUT', '/v1/sync/garden', $g['token'])[1]);
    assertSame(401, call('PUT', '/v1/sync/garden', $wrong)[0]);
});

test('garden: the secret itself is not in the database', function () {
    $g = garden();
    $row = db()->query('SELECT * FROM garden WHERE id = ' . db()->quote($g['id']))->fetch();
    assertTrue(!in_array(hex2bin(explode('.', $g['token'])[2]), $row, true));
});

test('garden: one address can make 20 a day', function () {
    db()->exec('DELETE FROM rate_limit');
    $from = static fn (string $ip): int => call('PUT', '/v1/sync/garden', newToken(), null, ["CF-Connecting-IP: $ip"])[0];
    for ($i = 0; $i < 20; $i++) {
        assertSame(200, $from("2001:db8:1:1::$i"));
    }
    assertSame(429, $from('2001:db8:1:1::ffff'));
    assertSame(200, $from('2001:db8:1:2::1'));
});

test('records: another device gets what one stored, in order', function () {
    $g = garden();
    [$a, $b, $a2] = [cipher(), cipher(), cipher()];
    [$status, $body] = push($g, [['id' => REC_A, 'base' => 0, 'data' => $a], ['id' => REC_B, 'base' => 0, 'data' => $b]]);
    assertSame(200, $status);
    assertSame([['id' => REC_A, 'ok' => true, 'version' => 1], ['id' => REC_B, 'ok' => true, 'version' => 1]], $body['results']);
    $all = pull($g)[1];
    assertSame([['id' => REC_A, 'version' => 1, 'data' => $a], ['id' => REC_B, 'version' => 1, 'data' => $b]], $all['records']);
    assertSame([2, false], [$all['next'], $all['more']]);
    push($g, [['id' => REC_A, 'base' => 1, 'data' => $a2]]);
    assertSame(['epoch' => $g['epoch'], 'next' => 3, 'more' => false, 'records' => [['id' => REC_A, 'version' => 2, 'data' => $a2]]], pull($g, 2)[1]);
    assertSame([], pull($g, 3)[1]['records']);
});

test('records: a change made without knowing the last one is refused, and the others are stored', function () {
    $g = garden();
    $first = cipher();
    push($g, [['id' => REC_A, 'base' => 0, 'data' => $first]]);
    [$status, $body] = push($g, [['id' => REC_A, 'base' => 0, 'data' => cipher()], ['id' => REC_B, 'base' => 0, 'data' => cipher()], ]);
    assertSame(200, $status);
    assertSame([['id' => REC_A, 'ok' => false, 'version' => 1], ['id' => REC_B, 'ok' => true, 'version' => 1]], $body['results']);
    assertSame($first, pull($g)[1]['records'][0]['data']);
    assertSame(false, push($g, [['id' => REC_B, 'base' => 7, 'data' => cipher()]])[1]['results'][0]['ok']);
});

test('records: gardens never see each other', function () {
    [$g, $h] = [garden(), garden()];
    push($g, [['id' => REC_A, 'base' => 0, 'data' => cipher()]]);
    assertSame([], pull($h)[1]['records']);
    assertSame(true, push($h, [['id' => REC_A, 'base' => 0, 'data' => cipher()]])[1]['results'][0]['ok']);
    assertSame(1, count(pull($g)[1]['records']));
});

test('records: a large garden comes in pages without gaps', function () {
    $g = garden();
    for ($page = 0; $page < 6; $page++) {
        $records = [];
        for ($i = 0; $i < 200; $i++) {
            $records[] = ['id' => sprintf('%032x', $page * 200 + $i + 1), 'base' => 0, 'data' => cipher()];
        }
        assertSame(200, push($g, $records)[0]);
    }
    [$since, $seen, $pages] = [0, [], 0];
    do {
        $body = pull($g, $since)[1];
        array_push($seen, ...array_column($body['records'], 'id'));
        $since = $body['next'];
        $pages++;
    } while ($body['more']);
    assertSame([1200, 1200, 1200, 3], [count($seen), count(array_unique($seen)), $since, $pages]);
    // Large records make a page end sooner.
    push($g, array_map(static fn (int $i) => ['id' => sprintf('%032x', 5000 + $i), 'base' => 0, 'data' => cipher(60_000)], range(1, 40)));
    $body = pull($g, 1200)[1];
    assertTrue($body['more'] && count($body['records']) < 40);
    assertSame(40, count($body['records']) + count(pull($g, $body['next'])[1]['records']));
});

test('records: devices that push at the same time all get their own place', function () {
    $g = garden();
    $multi = curl_multi_init();
    $handles = [];
    for ($i = 1; $i <= 12; $i++) {
        $h = curl_init('http://127.0.0.1:' . API_PORT . '/v1/sync/records');
        // All of them change record A, and each adds one of its own.
        $records = [['id' => REC_A, 'base' => 0, 'data' => cipher()], ['id' => sprintf('%032x', 1000 + $i), 'base' => 0, 'data' => cipher()]];
        curl_setopt_array($h, [CURLOPT_RETURNTRANSFER => true, CURLOPT_PROXY => '', CURLOPT_HTTPHEADER => ["Authorization: Bearer $g[token]"],
            CURLOPT_POSTFIELDS => json_encode(['epoch' => $g['epoch'], 'records' => $records])]);
        curl_multi_add_handle($multi, $h);
        $handles[] = $h;
    }
    do {
        curl_multi_exec($multi, $running);
        curl_multi_select($multi);
    } while ($running > 0);
    $won = 0;
    foreach ($handles as $h) {
        $results = json_decode((string) curl_multi_getcontent($h), true)['results'];
        $won += $results[0]['ok'] ? 1 : 0;
        assertSame(true, $results[1]['ok']);
    }
    assertSame(1, $won);
    assertSame([13, 13], [count(pull($g)[1]['records']), pull($g)[1]['next']]);
});

test('records: bad input is refused', function () {
    $g = garden();
    $ok = ['id' => REC_A, 'base' => 0, 'data' => cipher()];
    foreach ([
        [], 'x', [$ok, $ok], [['id' => strtoupper(REC_A)] + $ok], [['base' => -1] + $ok], [['base' => '0'] + $ok],
        [['data' => '***'] + $ok], [['data' => cipher(41)] + $ok], [['data' => cipher(64 * 1024 + 1)] + $ok], ['a' => $ok],
        array_fill(0, 201, $ok),
    ] as $i => $records) {
        assertSame(400, call('POST', '/v1/sync/records', $g['token'], ['epoch' => $g['epoch'], 'records' => $records])[0], "case $i");
    }
    assertSame(400, call('POST', '/v1/sync/records', $g['token'], '{')[0]);
    assertSame(400, call('GET', "/v1/sync/records?since=-1&epoch=$g[epoch]", $g['token'])[0]);
    assertSame(405, call('PATCH', '/v1/sync/records', $g['token'])[0]);
    assertSame(0, pull($g)[1]['next']);
});

test('records: after the server lost its memory, devices are told to start over', function () {
    $g = garden();
    assertSame([409, ['error' => 'start_over']], pull($g, 5));
    assertSame(409, call('GET', '/v1/sync/records?since=0&epoch=other', $g['token'])[0]);
    assertSame(409, push(['epoch' => 'other'] + $g, [['id' => REC_A, 'base' => 0, 'data' => cipher()]])[0]);
});

test('subscription: without one nothing is stored; after one, everything can still be read and deleted', function () {
    db()->exec('DELETE FROM rate_limit');
    $token = newToken();
    $body = call('PUT', '/v1/sync/garden', $token)[1];
    assertSame('none', $body['subscription']['state']);
    $new = ['token' => $token, 'epoch' => $body['epoch']];
    assertSame([402, ['error' => 'subscription_required']], push($new, [['id' => REC_A, 'base' => 0, 'data' => cipher()]]));
    assertSame(402, call('PUT', '/v1/sync/photos/' . REC_A, $token, random_bytes(100))[0]);

    $g = garden();
    push($g, [['id' => REC_A, 'base' => 0, 'data' => cipher()]]);
    Subscriptions::set(db(), $g['ref'], 'gift', $g['ref'], new DateTimeImmutable('-1 minute'), false);
    $state = call('GET', '/v1/sync/garden', $g['token'])[1]['subscription'];
    assertSame(['lapsed', false], [$state['state'], $state['renews']]);
    assertSame(402, push($g, [['id' => REC_A, 'base' => 1, 'data' => cipher()]])[0]);
    assertSame(1, count(pull($g)[1]['records']));
    assertSame(200, call('DELETE', '/v1/sync/garden', $g['token'])[0]);
    assertSame(401, call('GET', '/v1/sync/garden', $g['token'])[0]);
});

test('subscription: the newest end counts, and an unknown billing_ref is reported', function () {
    $g = garden('+3 days', false);
    assertTrue(Subscriptions::set(db(), $g['ref'], 'stripe', 'sub_1', new DateTimeImmutable('-1 year'), false));
    assertSame('active', call('GET', '/v1/sync/garden', $g['token'])[1]['subscription']['state']);
    assertSame(false, Subscriptions::set(db(), '00000000-0000-4000-8000-000000000000', 'stripe', 'sub_2', new DateTimeImmutable('+1 year'), true));
    assertSame(false, Subscriptions::set(db(), 'x', 'stripe', 'sub_2', new DateTimeImmutable('+1 year'), true));
});

test('photos: come back as they were, count towards the total, and go with the garden', function () {
    $g = garden('+30 days', false);
    $photo = random_bytes(300_000);
    assertSame([200, ['stored' => true]], call('PUT', '/v1/sync/photos/' . REC_A, $g['token'], $photo));
    assertTrue(call('GET', '/v1/sync/photos/' . REC_A, $g['token'])[1] === $photo);
    call('PUT', '/v1/sync/photos/' . REC_A, $g['token'], random_bytes(200_000));
    call('PUT', '/v1/sync/photos/' . REC_B, $g['token'], random_bytes(1000));
    assertSame(201_000, call('GET', '/v1/sync/garden', $g['token'])[1]['photo_bytes']);
    call('DELETE', '/v1/sync/photos/' . REC_A, $g['token']);
    call('DELETE', '/v1/sync/photos/' . REC_A, $g['token']);
    assertSame(1000, call('GET', '/v1/sync/garden', $g['token'])[1]['photo_bytes']);
    assertSame(404, call('GET', '/v1/sync/photos/' . REC_A, $g['token'])[0]);
    assertSame(404, call('GET', '/v1/sync/photos/' . REC_B, garden()['token'])[0]);
    assertSame(413, call('PUT', '/v1/sync/photos/' . REC_B, $g['token'], random_bytes(Photos::MAX_SIZE + 1))[0]);
    $hex = bin2hex($g['id']);
    $folder = Photos::$root . '/' . substr($hex, 0, 2) . "/$hex";
    assertSame(1, count(glob("$folder/*")));
    assertSame(200, call('DELETE', '/v1/sync/garden', $g['token'])[0]);
    assertTrue(!file_exists($folder));
});

test('photos: a full garden takes no more', function () {
    $g = garden();
    db()->exec('UPDATE garden SET photo_bytes = ' . (Photos::MAX_TOTAL - 500) . ' WHERE id = ' . db()->quote($g['id']));
    assertSame([413, ['error' => 'full']], call('PUT', '/v1/sync/photos/' . REC_A, $g['token'], random_bytes(501)));
    assertSame(200, call('PUT', '/v1/sync/photos/' . REC_A, $g['token'], random_bytes(500))[0]);
});

test('delete: not while a subscription goes on', function () {
    $g = garden();
    assertSame([409, ['error' => 'subscription_renews']], call('DELETE', '/v1/sync/garden', $g['token']));
    Subscriptions::set(db(), $g['ref'], 'gift', $g['ref'], new DateTimeImmutable('+30 days'), false);
    assertSame(200, call('DELETE', '/v1/sync/garden', $g['token'])[0]);
});

test('take-over: a new code gets the subscription, under the name the payment provider knows', function () {
    $old = garden();
    push($old, [['id' => REC_A, 'base' => 0, 'data' => cipher()]]);
    $token = newToken();
    call('PUT', '/v1/sync/garden', $token);
    assertSame(401, call('POST', '/v1/sync/garden/take-over', $token, ['from' => newToken()])[0]);
    [$status, $body] = call('POST', '/v1/sync/garden/take-over', $token, ['from' => $old['token']]);
    assertSame([200, 'active', $old['ref']], [$status, $body['subscription']['state'], $body['billing_ref']]);
    // A second try, after an answer that never arrived, changes nothing.
    assertSame($body, call('POST', '/v1/sync/garden/take-over', $token, ['from' => $old['token']])[1]);
    // The old one cannot store any more, can be read until it is deleted, and the provider still finds the subscription.
    assertSame(402, push($old, [['id' => REC_A, 'base' => 1, 'data' => cipher()]])[0]);
    assertSame(1, count(pull($old)[1]['records']));
    assertSame(200, call('DELETE', '/v1/sync/garden', $old['token'])[0]);
    assertTrue(Subscriptions::set(db(), $old['ref'], 'gift', $old['ref'], new DateTimeImmutable('+60 days'), true));
    assertSame('active', call('GET', '/v1/sync/garden', $token)[1]['subscription']['state']);
});

test('devices: each says who it is, and one can shut out another, but not the garden', function () {
    $g = garden();
    [$a, $b] = [device($g), device($g)];
    [$nameA, $nameB] = [cipher(), cipher()];
    assertSame([], call('GET', '/v1/sync/garden', $a['token'])[1]['devices']);
    call('PUT', '/v1/sync/device', $a['token'], ['data' => $nameA]);
    [$status, $body] = call('PUT', '/v1/sync/device', $b['token'], ['data' => $nameB]);
    assertSame([200, ['devices' => [['id' => $a['device'], 'data' => $nameA], ['id' => $b['device'], 'data' => $nameB]]]], [$status, $body]);
    $again = cipher();
    call('PUT', '/v1/sync/device', $a['token'], ['data' => $again]);
    assertSame([$again, $nameB], array_column(call('GET', '/v1/sync/garden', $g['token'])[1]['devices'], 'data'));

    [$status, $body] = call('DELETE', "/v1/sync/devices/$b[device]", $a['token']);
    assertSame([200, [$a['device']]], [$status, array_column($body['devices'], 'id')]);
    foreach ([['GET', 'garden'], ['PUT', 'garden'], ['PUT', 'device'], ['GET', "records?since=0&epoch=$g[epoch]"], ['GET', 'photos/' . REC_A], ['DELETE', 'garden'], ['DELETE', "devices/$a[device]"]] as [$method, $path]) {
        assertSame([401, ['error' => 'device_removed']], call($method, "/v1/sync/$path", $b['token'], $method === 'PUT' ? ['data' => $nameB] : null), "$method $path");
    }
    assertSame([401, ['error' => 'device_removed']], push($b, [['id' => REC_A, 'base' => 0, 'data' => cipher()]]));
    assertSame(200, push($a, [['id' => REC_A, 'base' => 0, 'data' => cipher()]])[0]);
    // Connected again, it is another device.
    assertSame(200, call('GET', '/v1/sync/garden', device($g)['token'])[0]);
    // A wrong secret does not learn that a device was removed.
    assertSame('unknown_garden', call('GET', '/v1/sync/garden', 'rjp1.' . bin2hex($g['id']) . '.' . str_repeat('0', 64) . ".$b[device]")[1]['error']);
});

test('devices: one that stops leaves the list, and is not shut out', function () {
    $a = device(garden());
    call('PUT', '/v1/sync/device', $a['token'], ['data' => cipher()]);
    assertSame([200, ['devices' => []]], call('DELETE', "/v1/sync/devices/$a[device]", $a['token']));
    assertSame(200, call('GET', '/v1/sync/garden', $a['token'])[0]);
});

test('devices: belong to one garden, and bad input is refused', function () {
    [$g, $h] = [garden(), garden()];
    $a = device($g);
    call('PUT', '/v1/sync/device', $a['token'], ['data' => cipher()]);
    assertSame(200, call('DELETE', "/v1/sync/devices/$a[device]", $h['token'])[0]);
    assertSame(1, count(call('GET', '/v1/sync/garden', $a['token'])[1]['devices']));
    foreach ([null, '', '***', 5, cipher(1025)] as $data) {
        assertSame(400, call('PUT', '/v1/sync/device', $a['token'], ['data' => $data])[0]);
    }
    assertSame(400, call('PUT', '/v1/sync/device', $g['token'], ['data' => cipher()])[0]);
    assertSame(401, call('GET', '/v1/sync/garden', "$g[token].abc")[0]);
});

test('devices: the list has an end', function () {
    $g = garden();
    $first = device($g);
    call('PUT', '/v1/sync/device', $first['token'], ['data' => cipher()]);
    for ($i = 0; $i < 50; $i++) {
        call('PUT', '/v1/sync/device', device($g)['token'], ['data' => cipher()]);
    }
    $ids = array_column(call('GET', '/v1/sync/garden', $first['token'])[1]['devices'], 'id');
    assertSame([50, false], [count($ids), in_array($first['device'], $ids, true)]);
});

test('pairing: a sealed code waits ten minutes for the new device', function () {
    $g = garden();
    $id = bin2hex(random_bytes(16));
    [$first, $second] = [cipher(87), cipher(87)];
    assertSame([200, ['data' => null]], call('GET', "/v1/sync/pair/$id"));
    assertSame(401, call('PUT', "/v1/sync/pair/$id", null, ['data' => $first])[0]);
    assertSame(200, call('PUT', "/v1/sync/pair/$id", $g['token'], ['data' => $first])[0]);
    assertSame([200, ['data' => $first]], call('GET', "/v1/sync/pair/$id"));
    // Again after an answer that got lost, but not over the one of somebody else.
    assertSame(200, call('PUT', "/v1/sync/pair/$id", $g['token'], ['data' => $second])[0]);
    assertSame([409, ['error' => 'answered']], call('PUT', "/v1/sync/pair/$id", garden()['token'], ['data' => $first]));
    assertSame($second, call('GET', "/v1/sync/pair/$id")[1]['data']);
    db()->exec('UPDATE sync_pair SET expires_at = expires_at - INTERVAL 10 MINUTE');
    assertSame(null, call('GET', "/v1/sync/pair/$id")[1]['data']);
    foreach ([null, '***', cipher(257)] as $data) {
        assertSame(400, call('PUT', "/v1/sync/pair/$id", $g['token'], ['data' => $data])[0]);
    }
});

test('clean-up: once a day, only what is past its time', function () {
    db()->exec('DELETE FROM garden');
    [$paid, $lapsed, $gone] = [garden(), garden('-89 days', false), garden('-91 days', false)];
    $unpaid = newToken();
    call('PUT', '/v1/sync/garden', $unpaid);
    $exists = static fn (string $token): bool => call('GET', '/v1/sync/garden', $token)[0] === 200;
    db()->exec('DELETE FROM rate_limit');
    Garden::cleanUp(db());
    assertSame([true, true, false, true], array_map($exists, [$paid['token'], $lapsed['token'], $gone['token'], $unpaid]));
    db()->exec('UPDATE garden SET created_at = created_at - INTERVAL 31 DAY');
    Garden::cleanUp(db());
    assertSame(true, $exists($unpaid));
    db()->exec('DELETE FROM rate_limit');
    Garden::cleanUp(db());
    assertSame([true, true, false], array_map($exists, [$paid['token'], $lapsed['token'], $unpaid]));
});

test('gift: a tester gets sync by the support number', function () {
    db()->exec('DELETE FROM rate_limit');
    $token = newToken();
    $ref = call('PUT', '/v1/sync/garden', $token)[1]['billing_ref'];
    exec('php ' . escapeshellarg(getenv('RJP_API_ROOT') . '/release/src/gift.php') . " $ref 30", $out, $code);
    assertSame(0, $code);
    assertSame(['active', 'gift'], array_slice(array_values(array_intersect_key(call('GET', '/v1/sync/garden', $token)[1]['subscription'], ['state' => 1, 'provider' => 1])), 0));
});

test('the API without a database config is not available, and says nothing more', function () {
    try {
        Config::load('database', tempDir());
        throw new AssertionError('expected an ApiError');
    } catch (ApiError $e) {
        assertSame([503, 'not_configured'], [$e->status, $e->error]);
    }
});

test('sync: with a second account, the first one needs no right to change tables', function () {
    $dir = sys_get_temp_dir() . '/rjp-migrations-' . bin2hex(random_bytes(4));
    mkdir($dir);
    file_put_contents("$dir/9999_probe.sql", "CREATE TABLE probe (id INT) ENGINE=InnoDB;\n");
    $asked = 0;
    // The account for tables is played by a connection of its own; the first one refuses to change any.
    $reader = new class(getenv('RJP_DB_DSN') ?: 'mysql:host=127.0.0.1;dbname=rjp_test;charset=utf8mb4', getenv('RJP_DB_USER') ?: 'rjp', getenv('RJP_DB_PASSWORD') ?: 'rjp') extends PDO {
        public function exec(string $statement): int|false
        {
            throw new LogicException("not allowed: $statement");
        }
    };
    $admin = function () use (&$asked): PDO {
        $asked++;
        return db();
    };
    try {
        Database::migrate($reader, $dir, $admin);
        Database::migrate($reader, $dir, $admin);
        assertSame(1, $asked);
        assertSame(0, (int) db()->query('SELECT count(*) FROM probe')->fetchColumn());
    } finally {
        db()->exec('DROP TABLE IF EXISTS probe');
        db()->exec("DELETE FROM migration WHERE name = '9999_probe.sql'");
        unlink("$dir/9999_probe.sql");
        rmdir($dir);
    }
});

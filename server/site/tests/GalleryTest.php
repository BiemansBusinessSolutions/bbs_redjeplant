<?php
declare(strict_types=1);

const LEAF = '11111111-1111-5111-8111-111111111111';
const WHOLE = '22222222-2222-5222-8222-222222222222';
const PLANT = 'aaaaaaaa-aaaa-5aaa-8aaa-aaaaaaaaaaaa';

function vote(string $photo, int $vote, ?string $voter = null): int
{
    return call('PUT', "/v1/gallery/votes/$photo", null, ['voter' => $voter ?? bin2hex(random_bytes(16)), 'vote' => $vote])[0];
}

function noVotes(): void
{
    db()->exec('DELETE FROM photo_vote');
    db()->exec('DELETE FROM rate_limit');
}

test('gallery: likes and dislikes add up per photo', function (): void {
    noVotes();
    assertSame([200, ['scores' => []]], call('GET', '/v1/gallery/scores/' . PLANT));
    assertSame([200, 200, 200, 200], [vote(LEAF, 1), vote(LEAF, 1), vote(WHOLE, -1), vote('33333333-3333-5333-8333-333333333333', 1)]);
    assertSame([200, ['scores' => [LEAF => 2, WHOLE => -1]]], call('GET', '/v1/gallery/scores/' . PLANT));
});

test('gallery: a device has one vote per photo, and can change it or take it back', function (): void {
    noVotes();
    $voter = bin2hex(random_bytes(16));
    vote(LEAF, 1, $voter);
    vote(LEAF, 1, $voter);
    assertSame([LEAF => 1], call('GET', '/v1/gallery/scores/' . PLANT)[1]['scores']);
    vote(LEAF, -1, $voter);
    assertSame([LEAF => -1], call('GET', '/v1/gallery/scores/' . PLANT)[1]['scores']);
    vote(LEAF, 0, $voter);
    assertSame([], call('GET', '/v1/gallery/scores/' . PLANT)[1]['scores']);
});

test('gallery: refuses what is not a vote', function (): void {
    noVotes();
    assertSame(404, vote('99999999-9999-5999-8999-999999999999', 1));
    assertSame(400, vote(LEAF, 2));
    assertSame(400, vote(LEAF, 1, 'me'));
    assertSame(400, call('PUT', '/v1/gallery/votes/' . LEAF, null, ['voter' => bin2hex(random_bytes(16)), 'vote' => '1'])[0]);
    assertSame(404, call('POST', '/v1/gallery/votes/' . LEAF, null, [])[0]);
});

test('gallery: one address cannot push a photo up', function (): void {
    noVotes();
    for ($i = 0; $i < 10; $i++) {
        assertSame(200, vote(LEAF, 1));
    }
    assertSame(429, vote(LEAF, 1));
    assertSame(200, vote(WHOLE, 1));
});

test('gallery: sends the photos of the list and no other file', function (): void {
    $folder = getenv('RJP_API_ROOT') . '/.deploy/gallery';
    @mkdir($folder, 0700, true);
    foreach (['inat-22-l.jpg', 'inat-22-m.jpg', 'inat-23-l.jpg'] as $name) {
        file_put_contents("$folder/$name", "photo $name");
    }
    assertSame([200, 'photo inat-22-l.jpg'], call('GET', '/data/gallery/inat-22-l.jpg'));
    assertSame([200, 'photo inat-22-m.jpg'], call('GET', '/data/gallery/inat-22-m.jpg'));
    assertSame(404, call('GET', '/data/gallery/inat-23-l.jpg')[0]);
    assertSame(404, call('GET', '/data/gallery/..%2fdatabase.php')[0]);
});

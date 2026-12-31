import assert from 'node:assert/strict';
import { test } from 'node:test';
import { changesOf, gameImage, kindOf, sumOf, summaryOf, versionOf } from './card-data.mjs';

const bundle = (files) => JSON.stringify({ format: 'eras-card-bundle/1', files: Object.entries(files).map(([path, text]) => ({ path, text })) }) + '\n';
const SERVER = 'drive_manager/src/main/java/com/drive/drive_manager/service/WalletService.java';
const ENGINE = 'eras-engine/src/commonMain/kotlin/com/drive/drive_manager/simulator/engine/EffectEngine.kt';
const CARD = 'eras-engine/cards/E1/falis.json';

test('only cards (with their tests) are published without a deploy', () => {
  assert.deepEqual(kindOf([CARD]), { cardsOnly: true, publish: true });
  assert.deepEqual(kindOf([CARD, 'eras-engine/src/commonTest/kotlin/CardBundleTest.kt', 'drive_manager/src/test/java/E1Test.java', 'eras-engine/README.md']), { cardsOnly: true, publish: true });
});

test('anything the server ships deploys it; a change to the engine leaves its cards to the deploys', () => {
  assert.deepEqual(kindOf([CARD, SERVER]), { cardsOnly: false, publish: true });
  assert.deepEqual(kindOf([CARD, ENGINE]), { cardsOnly: false, publish: false });
  assert.deepEqual(kindOf([CARD, 'drive_manager/src/test/resources/simulator/st1-cards.json']), { cardsOnly: false, publish: true });
  assert.deepEqual(kindOf([CARD, 'eras-engine/build.gradle.kts']), { cardsOnly: false, publish: true });
  assert.deepEqual(kindOf([SERVER]), { cardsOnly: false, publish: false });
  // Tests alone, or a push with nothing to compare: as always
  assert.deepEqual(kindOf(['drive_manager/src/test/java/E1Test.java']), { cardsOnly: false, publish: false });
  assert.deepEqual(kindOf([]), { cardsOnly: false, publish: false });
});

test('a version is always later than the one in use, and names its file by what it holds', () => {
  const text = bundle({ 'E1/a.json': '{}' });
  const v = versionOf(text, 'e', 'c', { number: 10 }, 5000);
  assert.equal(v.number, 11);
  assert.equal(versionOf(text, 'e', 'c', null, 5000).number, 5);
  assert.equal(v.file, `11-${sumOf(text).slice(0, 16)}.json`);
  assert.equal(v.cards, 1);
  assert.equal(sumOf(text), sumOf(text.trimEnd()));
});

test('says which cards are new, changed and gone', () => {
  const next = bundle({ 'E1/a.json': '1', 'E1/b.json': '2', 'E1/c.json': '3' });
  const changes = changesOf(bundle({ 'E1/a.json': '1', 'E1/b.json': '0', 'E1/z.json': '9' }), next);
  assert.deepEqual(changes, { added: ['E1/c.json'], changed: ['E1/b.json'], removed: ['E1/z.json'] });
  const summary = summaryOf(versionOf(next, 'e', 'c', null), changes, false);
  assert.match(summary, /Nuevas \(1\)[\s\S]*E1\/c\.json[\s\S]*Cambiadas \(1\)[\s\S]*E1\/b\.json[\s\S]*Quitadas \(1\)/);
});

test("the engine compared is the game's while it runs apart, else the whole server's", () => {
  const ssm = (values) => (name) => values[name] ?? null;
  const [SERVER_IMAGE, GAME_IMAGE] = ['/eras/prod/drive-manager/image', '/eras/prod/game/image'];
  assert.equal(gameImage(ssm({ [SERVER_IMAGE]: 'r:a', [GAME_IMAGE]: 'r:b' })), 'r:b');
  assert.equal(gameImage(ssm({ [SERVER_IMAGE]: 'r:a', [GAME_IMAGE]: 'none' })), 'r:a');
  assert.equal(gameImage(ssm({ [SERVER_IMAGE]: 'r:a' })), 'r:a');
});

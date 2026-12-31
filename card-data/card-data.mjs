#!/usr/bin/env node
// The published cards: the programmed cards as a file of the site (https://www.erastcg.com/card-data), so a card's effect
// reaches the server (simulator/engine/PublishedCards.java) and the site (eras-web, published-cards.ts) without a deploy.
// The workflow publish-cards.yml runs it; nothing here is run by the server.
//
//   node card-data.mjs kind <base sha> <sha>                    # what a push changed: cards_only, publish
//   node card-data.mjs prepare <engine's npm package> <out>     # the next version and what it changes (summary.md)
//   node card-data.mjs back <number> <out>                      # an earlier version, to be published again
//   node card-data.mjs publish <out>                            # uploads it (AWS credentials) and checks it arrived
//
// In the site's bucket: card-data/<number>-<id>.json (a card bundle, never changed), card-data/<number>.version.json
// (what current.json said of it) and card-data/current.json (the version in use).
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { appendFileSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { pathToFileURL } from 'node:url';

export const FORMAT = 'eras-card-data/1';
const SITE = process.env.CARD_DATA_URL ?? 'https://www.erastcg.com/card-data';
const REGION = 'us-east-2';
/** What published cards run on (the engine's id is this folder summed up: eras-engine/build.gradle.kts, engineInfo). */
const ENGINE_SOURCE = 'eras-engine/src/commonMain/';

/** The SHA-256 of a bundle's text without its last line break, as the server and the site sum it up. */
export const sumOf = (bundle) => createHash('sha256').update(bundle.trimEnd()).digest('hex');

/** What a push changed: only cards (no deploy: they are published), and whether its cards can be published. */
export function kindOf(paths) {
  const card = (p) => p.startsWith('eras-engine/cards/');
  // Tests and notes ship nothing; the starter decks (st1–st4) are read from the tests' folder by the engine's build
  const shipsNothing = (p) =>
    /^eras-engine\/src\/[A-Za-z]+Test\//.test(p) ||
    (p.startsWith('drive_manager/src/test/') && !/\/simulator\/st[1-4]-cards\.json$/.test(p)) ||
    p.endsWith('.md');
  const cards = paths.some(card);
  return {
    cardsOnly: cards && paths.every((p) => card(p) || shipsNothing(p)),
    // With a change to the engine, the deploys carry the cards: the engine out there could not run them
    publish: cards && !paths.some((p) => p.startsWith(ENGINE_SOURCE)),
  };
}

/** The version of `bundle`: later than `current` whatever the clock says. */
export function versionOf(bundle, engine, commit, current, now = Date.now()) {
  const sha256 = sumOf(bundle);
  const number = Math.max(Math.floor(now / 1000), (current?.number ?? 0) + 1);
  return { format: FORMAT, number, engine, file: `${number}-${sha256.slice(0, 16)}.json`, sha256, cards: filesOf(bundle).size, commit, publishedAt: new Date(now).toISOString() };
}

const filesOf = (bundle) => new Map(JSON.parse(bundle).files.map((f) => [f.path, f.text]));

/** The card files `next` adds, changes and takes away. */
export function changesOf(previous, next) {
  const a = previous ? filesOf(previous) : new Map();
  const b = filesOf(next);
  return {
    added: [...b.keys()].filter((p) => !a.has(p)),
    changed: [...b.keys()].filter((p) => a.has(p) && a.get(p) !== b.get(p)),
    removed: [...a.keys()].filter((p) => !b.has(p)),
  };
}

export function summaryOf(version, changes, first) {
  const list = (title, paths) => (paths.length ? [`**${title} (${paths.length})**`, ...paths.slice(0, 100).map((p) => `- ${p}`), ''] : []);
  return [
    `## Cartas para publicar: versión ${version.number}`,
    '',
    `${version.cards} cartas programadas, motor \`${version.engine}\`.`,
    '',
    ...(first
      ? ['Es la primera publicación: no hay una anterior con la que comparar.', '']
      : [...list('Nuevas', changes.added), ...list('Cambiadas', changes.changed), ...list('Quitadas', changes.removed)]),
    'El servidor las toma en un par de minutos, sin reiniciarse: las partidas en curso siguen con las suyas. La web y las apps, al preparar una partida sin conexión.',
    '',
  ].join('\n');
}

/** The published version, or null when there is none (the site answers with an error or its page). */
async function published(path = 'current.json') {
  const text = await download(path);
  if (!text?.trimStart().startsWith('{')) return null;
  const version = JSON.parse(text);
  if (version.format !== FORMAT) throw new Error(`${path}: otro formato (${version.format})`);
  return version;
}

async function download(path) {
  const response = await fetch(`${SITE}/${path}`, { cache: 'no-store' });
  // A private bucket answers 403 for a file it does not have
  if (response.status === 403 || response.status === 404) return null;
  if (!response.ok) throw new Error(`${SITE}/${path}: ${response.status}`);
  return response.text();
}

function output(values) {
  const lines = Object.entries(values).map(([k, v]) => `${k}=${v}\n`).join('');
  if (process.env.GITHUB_OUTPUT) appendFileSync(process.env.GITHUB_OUTPUT, lines);
  process.stdout.write(lines);
}

function write(out, version, bundle, summary) {
  mkdirSync(out, { recursive: true });
  writeFileSync(join(out, 'version.json'), JSON.stringify(version, null, 2) + '\n');
  writeFileSync(join(out, 'bundle.json'), bundle.trimEnd());
  writeFileSync(join(out, 'summary.md'), summary);
  if (process.env.GITHUB_STEP_SUMMARY) appendFileSync(process.env.GITHUB_STEP_SUMMARY, summary);
  console.log(summary);
}

/**
 * The image that runs the cards in production: the game's while it runs apart (/eras/prod/game/image; "none" or no
 * parameter: it does not), else the whole server's. `parameter` reads one from SSM, null when it does not exist.
 */
export function gameImage(parameter) {
  const game = parameter('/eras/prod/game/image');
  return game && game !== 'none' ? game : parameter('/eras/prod/drive-manager/image');
}

const git = (...args) => execFileSync('git', args, { encoding: 'utf8' }).trim();
const aws = (...args) => {
  const profile = process.env.AWS_ACCESS_KEY_ID ? [] : ['--profile', 'eras'];
  return execFileSync('aws', [...args, ...profile, '--region', REGION], { encoding: 'utf8' }).trim();
};

/** A parameter's value; null when there is none. Any other failure (no permission) stops: guessing would compare the wrong engine. */
const parameter = (name) => {
  try {
    return aws('ssm', 'get-parameter', '--name', name, '--query', 'Parameter.Value', '--output', 'text');
  } catch (e) {
    if (String(e.stderr ?? '').includes('ParameterNotFound')) return null;
    throw e;
  }
};

const commands = {
  kind(base, sha) {
    // A new branch or a rewritten one has no base to compare with: a deploy as always
    let paths = [];
    try {
      paths = git('diff', '--name-only', base, sha).split('\n').filter(Boolean);
    } catch {
      console.log(`Sin comparación con ${base}`);
    }
    const kind = kindOf(paths);
    output({ cards_only: kind.cardsOnly, publish: kind.publish });
  },

  async prepare(dist, out) {
    const bundle = readFileSync(join(dist, 'card-bundle.json'), 'utf8');
    const { engine } = JSON.parse(readFileSync(join(dist, 'engine-info.json'), 'utf8'));
    const current = await published();
    if (current?.sha256 === sumOf(bundle) && current.engine === engine) {
      console.log(`Las cartas ya están publicadas (versión ${current.number})`);
      return output({ ready: false });
    }
    const previous = current ? await download(current.file) : null;
    const version = versionOf(bundle, engine, git('rev-parse', 'HEAD'), current);
    write(out, version, bundle, summaryOf(version, changesOf(previous, bundle), !previous));
    output({ ready: true });
  },

  async back(number, out) {
    if (!/^\d+$/.test(number)) throw new Error('El número de versión no es válido');
    const current = await published();
    const wanted = await published(`${number}.version.json`);
    if (!current || !wanted) throw new Error(`No existe la versión ${number}`);
    if (wanted.engine !== current.engine) throw new Error(`La versión ${number} es para otro motor (${wanted.engine}): el servidor no la usaría`);
    const bundle = await download(wanted.file);
    if (!bundle || sumOf(bundle) !== wanted.sha256) throw new Error(`${wanted.file} no está o llegó dañado`);
    const version = versionOf(bundle, wanted.engine, wanted.commit, current);
    write(out, version, bundle, summaryOf(version, changesOf(await download(current.file), bundle), false));
    output({ ready: true });
  },

  async publish(out) {
    const version = JSON.parse(readFileSync(join(out, 'version.json'), 'utf8'));
    const bundle = readFileSync(join(out, 'bundle.json'), 'utf8');
    if (sumOf(bundle) !== version.sha256) throw new Error('El paquete no es el que se preparó');
    const current = await published();
    if (current && current.number >= version.number) throw new Error(`Ya hay una versión posterior (${current.number}): hay que prepararla de nuevo`);

    // The server in production must run this engine, or it would leave these cards and also the ones it has now
    const deployed = String(gameImage(parameter)).split(':').pop();
    if (!/^[0-9a-f]{40}$/.test(deployed)) throw new Error(`No se reconoce la imagen de producción: ${deployed}`);
    if (git('diff', '--name-only', deployed, version.commit, '--', ENGINE_SOURCE))
      throw new Error('Producción tiene otro motor: primero hay que desplegar el servidor (ese despliegue ya lleva las cartas)');

    const stack = (key) =>
      aws('cloudformation', 'describe-stacks', '--stack-name', 'ErasSiteProd', '--query', `Stacks[0].Outputs[?OutputKey=='${key}'].OutputValue`, '--output', 'text');
    const bucket = `s3://${stack('BucketName')}/card-data`;
    const put = (file, name, cache) =>
      // As plain text: the Android app's native HTTP would parse a JSON body, and it could not be summed up
      aws('s3', 'cp', join(out, file), `${bucket}/${name}`, '--content-type', 'text/plain; charset=utf-8', '--cache-control', cache);
    const forever = 'public, max-age=31536000, immutable';
    put('bundle.json', version.file, forever);
    put('version.json', `${version.number}.version.json`, forever);
    const arrived = await download(version.file);
    if (!arrived || sumOf(arrived) !== version.sha256) throw new Error(`${version.file} no llegó bien: la versión en uso no cambió`);
    put('version.json', 'current.json', 'no-cache');
    aws('cloudfront', 'create-invalidation', '--distribution-id', stack('DistributionId'), '--paths', '/card-data/current.json');

    for (let i = 0; i < 24; i++) {
      if ((await published())?.number === version.number) return console.log(`Publicada la versión ${version.number} (${version.cards} cartas)`);
      await new Promise((r) => setTimeout(r, 5000));
    }
    throw new Error('Se subió, pero el sitio todavía muestra la versión anterior');
  },
};

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const [name, ...args] = process.argv.slice(2);
  if (!Object.hasOwn(commands, name ?? '') || args.length !== commands[name].length) {
    console.error('usage: card-data.mjs kind <base> <sha> | prepare <dist> <out> | back <number> <out> | publish <out>');
    process.exit(2);
  }
  await commands[name](...args);
}

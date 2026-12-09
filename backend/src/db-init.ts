import fs from 'fs';
import path from 'path';
import { config } from './config';
import { pool } from './db';

async function main() {
  if (config.databaseUrl.startsWith('memory://')) {
    console.log('[db] memory mode - schema handled automatically, skipping init');
    return;
  }

  const root = path.join(__dirname, '..');
  const schema = fs.readFileSync(path.join(root, 'schema.sql'), 'utf8');
  await pool.query(schema);
  console.log('[db] schema ready');

  if (process.argv.includes('--seed')) {
    const seed = fs.readFileSync(path.join(root, 'seed.sql'), 'utf8');
    await pool.query(seed);
    console.log('[db] seed ready');
  }
  await pool.end();
}

main().catch((err) => {
  console.error('[db-init]', err);
  process.exit(1);
});

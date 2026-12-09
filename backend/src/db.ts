import crypto from 'crypto';
import fs from 'fs';
import path from 'path';
import { Pool } from 'pg';
import { DataType, newDb } from 'pg-mem';
import { config } from './config';

function prepareSchema(source: string) {
  return source
    .replace(/CREATE EXTENSION[^;]*;/g, '')
    .replace(/CREATE OR REPLACE FUNCTION[\s\S]*?\$\$ LANGUAGE plpgsql;/g, '')
    .replace(/DROP TRIGGER[^;]*;/g, '')
    .replace(/CREATE TRIGGER[\s\S]*?set_updated_at\(\);/g, '');
}

function createPool(): Pool {
  if (!config.databaseUrl.startsWith('memory://')) {
    return new Pool({ connectionString: config.databaseUrl, max: 10 });
  }

  const memory = newDb({ autoCreateForeignKeyIndices: true });
  memory.public.registerFunction({
    name: 'gen_random_uuid',
    returns: DataType.text,
    implementation: () => crypto.randomUUID(),
  });
  const root = path.join(__dirname, '..');
  memory.public.none(prepareSchema(fs.readFileSync(path.join(root, 'schema.sql'), 'utf8')));
  memory.public.none(fs.readFileSync(path.join(root, 'seed.sql'), 'utf8'));
  const adapter: any = memory.adapters.createPg();
  const memoryPool: Pool = new adapter.Pool();
  console.log('[db] in-memory demo database ready');
  return memoryPool;
}

export const pool = createPool();

if (typeof (pool as any).on === 'function') {
  pool.on('error', (err) => {
    console.error('[db] idle client error:', err.message);
  });
}

type Queryable = {
  query(text: string, params?: any[]): Promise<{ rows: any[] }>;
};

export async function query<T = any>(text: string, params: any[] = []): Promise<T[]> {
  const result = await pool.query(text, params);
  return result.rows as T[];
}

export async function one<T = any>(text: string, params: any[] = []): Promise<T | null> {
  const rows = await query<T>(text, params);
  return rows[0] || null;
}

export async function tx<T>(work: (db: Queryable) => Promise<T>): Promise<T> {
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    const result = await work(client as Queryable);
    await client.query('COMMIT');
    return result;
  } catch (err) {
    await client.query('ROLLBACK');
    throw err;
  } finally {
    client.release();
  }
}

import { one } from './db';
import { AppError } from './utils';
import { Role } from './types';

export type Actor = { id: string; role: Role };

type RequestFacts = {
  id: string;
  homeowner_id: string;
  status: string;
  isOwner: boolean;
  hasLiveBid: boolean;
  isInspector: boolean;
  isJobParty: boolean;
  inThread: boolean;
  isCommenter: boolean;
};

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

async function getRequestFacts(requestId: string, actor: Actor): Promise<RequestFacts> {
  if (!UUID_PATTERN.test(String(requestId || ''))) throw new AppError(400, 'Invalid request id');
  const row = await one<{ id: string; homeowner_id: string; status: string }>(
    'SELECT id, homeowner_id, status FROM service_requests WHERE id = $1',
    [requestId]
  );
  if (!row) throw new AppError(404, 'Request not found');
  const [bid, inspection, job, message, comment] = await Promise.all([
    one(
      `SELECT 1 FROM bids
       WHERE request_id = $1 AND technician_id = $2
         AND status NOT IN ('rejected','withdrawn') LIMIT 1`,
      [requestId, actor.id]
    ),
    one('SELECT 1 FROM inspections WHERE request_id = $1 AND technician_id = $2 LIMIT 1', [
      requestId,
      actor.id,
    ]),
    one(
      'SELECT 1 FROM jobs WHERE request_id = $1 AND (homeowner_id = $2 OR technician_id = $2) LIMIT 1',
      [requestId, actor.id]
    ),
    one(
      'SELECT 1 FROM messages WHERE request_id = $1 AND (sender_id = $2 OR receiver_id = $2) LIMIT 1',
      [requestId, actor.id]
    ),
    one('SELECT 1 FROM request_comments WHERE request_id = $1 AND technician_id = $2 LIMIT 1', [
      requestId,
      actor.id,
    ]),
  ]);
  return {
    id: row.id,
    homeowner_id: row.homeowner_id,
    status: row.status,
    isOwner: row.homeowner_id === actor.id,
    hasLiveBid: !!bid,
    isInspector: !!inspection,
    isJobParty: !!job,
    inThread: !!message,
    isCommenter: !!comment,
  };
}

function canViewRequest(actor: Actor, facts: RequestFacts) {
  return (
    actor.role === 'admin' ||
    facts.isOwner ||
    (actor.role === 'technician' &&
      (facts.hasLiveBid ||
        facts.isInspector ||
        facts.isJobParty ||
        facts.inThread ||
        facts.isCommenter ||
        ['open', 'inspection', 'bidding'].includes(facts.status)))
  );
}

export async function assertCanViewRequest(actor: Actor, requestId: string) {
  const facts = await getRequestFacts(requestId, actor);
  if (!canViewRequest(actor, facts)) throw new AppError(403, 'You cannot view this request');
  return facts;
}

export async function assertCanBidRequest(actor: Actor, requestId: string) {
  const facts = await getRequestFacts(requestId, actor);
  if (actor.role !== 'technician') throw new AppError(403, 'Only technicians can bid');
  if (!['open', 'inspection', 'bidding'].includes(facts.status)) {
    throw new AppError(409, 'This request is no longer accepting bids');
  }
}

export async function assertCanCommentOnRequest(actor: Actor, requestId: string) {
  const facts = await getRequestFacts(requestId, actor);
  const allowed =
    (actor.role === 'homeowner' && facts.isOwner) ||
    (actor.role === 'technician' &&
      (facts.hasLiveBid ||
        facts.isInspector ||
        facts.isJobParty ||
        facts.inThread ||
        ['open', 'inspection', 'bidding'].includes(facts.status)));
  if (!allowed) throw new AppError(403, 'You cannot comment on this request');
}

export async function assertCanViewJob(actor: Actor, jobId: string) {
  const job = await one<{ homeowner_id: string; technician_id: string }>(
    'SELECT homeowner_id, technician_id FROM jobs WHERE id = $1',
    [jobId]
  );
  if (!job) throw new AppError(404, 'Job not found');
  if (
    actor.role !== 'admin' &&
    job.homeowner_id !== actor.id &&
    job.technician_id !== actor.id
  ) {
    throw new AppError(403, 'You cannot view this job');
  }
}

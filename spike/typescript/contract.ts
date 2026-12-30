// Compile-time tests: `tsc` fails if a line marked @ts-expect-error compiles, or if any other line does not.
import type { components } from './build/api';
import type { components as Admin } from './build/admin';
import type { components as AdminDefault } from './build/admin-default';

type Command = components['schemas']['Command'];
type Batch = components['schemas']['CommandBatch'];

const base = {
  id: '0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c1001',
  sequence: 1,
  taskId: '0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c2001',
  occurredAt: '2026-12-30T09:40:00+01:00',
};

// The union is narrowed by `type`, and the switch is exhaustive without a default.
export function describe(command: Command): string {
  switch (command.type) {
    case 'create-task': return command.text;
    case 'start-task': return command.otherRunningTasks;
    case 'pause-task': return command.taskId;
    case 'finish-task': return command.taskId;
    case 'cancel-task': return command.taskId;
    case 'reopen-task': return command.taskId;
    case 'update-task': return command.title ?? '';
    case 'add-session': return command.endedAt;
    case 'update-session': return command.endedAt ?? '';
    case 'remove-session': return command.sessionId;
  }
}
// One case is missing: the function can end without a value.
// @ts-expect-error
export function incomplete(type: 'create-task' | 'start-task'): string {
  switch (type) {
    case 'create-task': return '';
  }
}

export const batch: Batch = {
  deviceId: '0b7f7a52-52cb-4d0e-9f7e-0d0f6a1c0001',
  sentAt: '2026-12-30T09:41:00+01:00',
  commands: [{ ...base, type: 'create-task', text: 'Incident', start: true, otherRunningTasks: 'interrupt' }],
};

// @ts-expect-error unknown type
export const unknownType: Command = { ...base, type: 'delete-task' };
// @ts-expect-error `text` is missing
export const noText: Command = { ...base, type: 'create-task', start: false };
// @ts-expect-error `otherRunningTasks` is mandatory on start-task
export const noChoice: Command = { ...base, type: 'start-task' };

// update-task: null erases, absent changes nothing, and a title cannot be erased.
export const eraseKey: Command = { ...base, type: 'update-task', key: null };
// @ts-expect-error a title cannot be null
export const eraseTitle: Command = { ...base, type: 'update-task', title: null };

// LIMIT: `if/then` has no equivalent in the generated types. This compiles, and the server refuses it.
export const limit: Command = { ...base, type: 'create-task', text: 'Incident', start: true };

// A property with a default stays optional only with --default-non-nullable=false.
export const disabled: Admin['schemas']['ProviderConfiguration'] = { enabled: false };
// @ts-expect-error without the option, `access` becomes mandatory
export const disabledByDefault: AdminDefault['schemas']['ProviderConfiguration'] = { enabled: false };

// The reference of the admin contract to the main contract is resolved to a real type, not to `unknown`.
type ExportedTask = Admin['schemas']['Export']['tasks'][number];
export const state: ExportedTask['workState'] = 'running';
// @ts-expect-error not a work state
export const wrongState: ExportedTask['workState'] = 'sleeping';

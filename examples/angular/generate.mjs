import { mkdir, writeFile } from 'node:fs/promises';
import openapiTS, { astToString } from 'openapi-typescript';

const url = process.argv[2] ?? 'http://localhost:8080/api/commands/openapi.json';
const response = await fetch(url);
if (!response.ok) {
    throw new Error(`OpenAPI request failed with HTTP ${response.status}`);
}

const spec = await response.json();
const operation = Object.entries(spec.paths).find(([, path]) => path.post?.operationId === 'submitCommand');
if (!operation) {
    throw new Error('No public command operation in the document');
}

const [route, path] = operation;
const base = spec.servers?.[0]?.url ?? '/';
for (const part of [base, route]) {
    if (!part.startsWith('/') || part.startsWith('//') || /[\\?#{}]/.test(part)) {
        throw new Error('Expected a same-origin server path and a literal command route');
    }
}
const request = path.post.requestBody.content['application/json'].schema;
const classes = new Map();
const results = [];
const declarations = [];
const quote = JSON.stringify;

for (const [name, ref] of Object.entries(request.discriminator.mapping)) {
    const identifier = name.split(/[^a-zA-Z0-9]+/).filter(Boolean)
        .map(part => part[0].toUpperCase() + part.slice(1)).join('');
    if (!/^[A-Z]/.test(identifier) || classes.has(identifier)) {
        throw new Error(`Choose a unique TypeScript class name for ${name}`);
    }

    const key = ref.split('/').at(-1);
    const schema = spec.components.schemas[key];
    const result = schema['x-result-schema']?.split('/').at(-1);
    const resultType = result ? `schemas[${quote(result)}] | null` : 'null';
    classes.set(identifier, schema);
    results.push(`    ${quote(name)}: ${resultType};`);
    declarations.push(`type data${identifier} = schemas[${quote(key)}]["data"];
export interface ${identifier} extends data${identifier} {}
export class ${identifier} {
    readonly [commandType] = ${quote(name)} as const;
}`);
}

const envelope = classes.values().next().value;
const retry = envelope.required.includes('idempotencyId') ? 'required'
    : envelope.properties.idempotencyId ? 'optional' : 'disabled';

const source = `// Generated from Command Kit OpenAPI. Regenerate after contract changes.
import type { components } from './schema';

type schemas = components['schemas'];
export const commandType = Symbol('commandType');
export const commandBasePath = ${quote(base)};
export const commandPath = ${quote(route)};
export type retryPolicy = ${quote(retry)};

${declarations.join('\n\n')}

export type command = ${[...classes.keys()].join(' | ')};
export interface results {
${results.join('\n')}
}
`;

const schema = astToString(await openapiTS(spec));
await mkdir('generated', { recursive: true });
await writeFile('generated/schema.ts', schema);
await writeFile('generated/commands.ts', source);

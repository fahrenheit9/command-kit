# Command sequence diagrams

Read each trace from top to bottom. MVC includes the controller and decoder. These examples use the default Spring bus, optional retry keys and a scoped host store. A successful HTTP call returns 200 with a result or 204 for a command with no result.

## First request with a retry key

The decoder fingerprints the submitted JSON before binding it to Java. The [host store](./storage) commits business changes, receipt and result together. K and A stand for separate UUIDs.

<div class="sequence" role="region" aria-label="First request with a retry key">
    <div style="--actors: 6">
        <strong>Client</strong>
        <strong>MVC</strong>
        <strong>Gateway</strong>
        <strong>Store</strong>
        <strong>Bus</strong>
        <strong>Handler</strong>
        <span class="call" style="grid-area: 2 / 2 / auto / 4"><b>Client to MVC</b> POST with key K</span>
        <span class="call" style="grid-area: 3 / 4 / auto / 6"><b>MVC to Gateway</b> Command + K + fingerprint</span>
        <span class="call" style="grid-area: 4 / 6 / auto / 8"><b>Gateway to Store</b> Authorize, check policy, then look up K in scope</span>
        <span class="call" style="grid-area: 5 / 8 / auto / 10"><b>Store to Bus</b> Reserve K and dispatch</span>
        <span class="call" style="grid-area: 6 / 10 / auto / 12"><b>Bus to Handler</b> Run pipeline, then invoke</span>
        <span class="reply" style="grid-area: 7 / 10 / auto / 12"><b>Handler to Bus</b> Business result</span>
        <span class="reply" style="grid-area: 8 / 8 / auto / 10"><b>Bus to Store</b> Result</span>
        <span class="reply" style="grid-area: 9 / 6 / auto / 8"><b>Store to Gateway</b> Commit and return receipt + result</span>
        <span class="reply" style="grid-area: 10 / 4 / auto / 6"><b>Gateway to MVC</b> New execution</span>
        <span class="reply" style="grid-area: 11 / 2 / auto / 4"><b>MVC to Client</b> 200 · Command-Id A · Idempotency-Replayed false</span>
    </div>
</div>

## Retry after a lost response

The gateway checks current permissions again. A match skips interceptors, validation and the handler. The response carries the current [correlation ID](./context).

<div class="sequence" role="region" aria-label="Retry after a lost response">
    <div style="--actors: 4">
        <strong>Client</strong>
        <strong>MVC</strong>
        <strong>Gateway</strong>
        <strong>Store</strong>
        <span class="call" style="grid-area: 2 / 2 / auto / 4"><b>Client to MVC</b> Retry with key K</span>
        <span class="call" style="grid-area: 3 / 4 / auto / 6"><b>MVC to Gateway</b> Command + K + fingerprint</span>
        <span class="call" style="grid-area: 4 / 6 / auto / 8"><b>Gateway to Store</b> Authorize, check policy, then look up K in scope</span>
        <span class="reply" style="grid-area: 5 / 6 / auto / 8"><b>Store to Gateway</b> Same type and fingerprint · load original execution</span>
        <span class="reply" style="grid-area: 6 / 4 / auto / 6"><b>Gateway to MVC</b> Original receipt + result</span>
        <span class="reply" style="grid-area: 7 / 2 / auto / 4"><b>MVC to Client</b> 200 · Command-Id A · Idempotency-Replayed true</span>
    </div>
</div>

## Same key with different input

Changing the payload while reusing K in the same scope leaves the original execution intact. Use a fresh key for a new intent.

<div class="sequence" role="region" aria-label="Same key with different input">
    <div style="--actors: 4">
        <strong>Client</strong>
        <strong>MVC</strong>
        <strong>Gateway</strong>
        <strong>Store</strong>
        <span class="call" style="grid-area: 2 / 2 / auto / 4"><b>Client to MVC</b> Changed input with key K</span>
        <span class="call" style="grid-area: 3 / 4 / auto / 6"><b>MVC to Gateway</b> Command + K + fingerprint</span>
        <span class="call" style="grid-area: 4 / 6 / auto / 8"><b>Gateway to Store</b> Authorize, check policy, then look up K in scope</span>
        <span class="reply" style="grid-area: 5 / 6 / auto / 8"><b>Store to Gateway</b> Type or fingerprint differs</span>
        <span class="reply" style="grid-area: 6 / 4 / auto / 6"><b>Gateway to MVC</b> Idempotency conflict</span>
        <span class="reply" style="grid-area: 7 / 2 / auto / 4"><b>MVC to Client</b> 409 Conflict</span>
    </div>
</div>

## HTTP without a retry key

Each accepted request runs independently. The gateway skips the store. A [required key policy](./idempotency#policy) rejects this request with HTTP 400 before dispatch.

<div class="sequence" role="region" aria-label="HTTP without a retry key">
    <div style="--actors: 5">
        <strong>Client</strong>
        <strong>MVC</strong>
        <strong>Gateway</strong>
        <strong>Bus</strong>
        <strong>Handler</strong>
        <span class="call" style="grid-area: 2 / 2 / auto / 4"><b>Client to MVC</b> POST /api/commands</span>
        <span class="call" style="grid-area: 3 / 4 / auto / 6"><b>MVC to Gateway</b> Submit decoded command</span>
        <span class="call" style="grid-area: 4 / 6 / auto / 8"><b>Gateway to Bus</b> Authorize, check policy and dispatch</span>
        <span class="call" style="grid-area: 5 / 8 / auto / 10"><b>Bus to Handler</b> Run pipeline, then invoke</span>
        <span class="reply" style="grid-area: 6 / 8 / auto / 10"><b>Handler to Bus</b> Result</span>
        <span class="reply" style="grid-area: 7 / 6 / auto / 8"><b>Bus to Gateway</b> Result</span>
        <span class="reply" style="grid-area: 8 / 4 / auto / 6"><b>Gateway to MVC</b> New receipt + result</span>
        <span class="reply" style="grid-area: 9 / 2 / auto / 4"><b>MVC to Client</b> 200 · Idempotency-Replayed false</span>
    </div>
</div>

## Access denied on a retry {#denied-retry}

A [handler rule](./security) can deny even a previously successful request. The gateway stops before scope resolution or store access.

<div class="sequence" role="region" aria-label="Access denied on a retry">
    <div style="--actors: 3">
        <strong>Client</strong>
        <strong>MVC</strong>
        <strong>Gateway</strong>
        <span class="call" style="grid-area: 2 / 2 / auto / 4"><b>Client to MVC</b> Retry with key K</span>
        <span class="call" style="grid-area: 3 / 4 / auto / 6"><b>MVC to Gateway</b> Submit decoded command</span>
        <span class="reply" style="grid-area: 4 / 4 / auto / 6"><b>Gateway to MVC</b> Authorization fails</span>
        <span class="reply" style="grid-area: 5 / 2 / auto / 4"><b>MVC to Client</b> 401 or 403</span>
    </div>
</div>

## Invalid JSON field type

An incompatible field type fails during [decoding](./http). The gateway never receives a submission.

<div class="sequence" role="region" aria-label="Invalid JSON field type">
    <div style="--actors: 3">
        <strong>Client</strong>
        <strong>MVC</strong>
        <strong>Decoder</strong>
        <span class="call" style="grid-area: 2 / 2 / auto / 4"><b>Client to MVC</b> POST with fractional quantity</span>
        <span class="call" style="grid-area: 3 / 4 / auto / 6"><b>MVC to Decoder</b> Bind quantity to int</span>
        <span class="reply" style="grid-area: 4 / 4 / auto / 6"><b>Decoder to MVC</b> Reject fractional number</span>
        <span class="reply" style="grid-area: 5 / 2 / auto / 4"><b>MVC to Client</b> 400 Bad Request</span>
    </div>
</div>

## Missing business value

For an unkeyed greeting with `data: {}`, the decoder leaves the name null. The [configured validator](./pipeline) rejects it before the handler runs. The host chooses the HTTP status.

<div class="sequence" role="region" aria-label="Missing business value">
    <div style="--actors: 5">
        <strong>Client</strong>
        <strong>MVC</strong>
        <strong>Gateway</strong>
        <strong>Bus</strong>
        <strong>Validator</strong>
        <span class="call" style="grid-area: 2 / 2 / auto / 4"><b>Client to MVC</b> POST /api/commands</span>
        <span class="call" style="grid-area: 3 / 4 / auto / 6"><b>MVC to Gateway</b> Submit decoded command</span>
        <span class="call" style="grid-area: 4 / 6 / auto / 8"><b>Gateway to Bus</b> Authorize and dispatch</span>
        <span class="call" style="grid-area: 5 / 8 / auto / 10"><b>Bus to Validator</b> Interceptors proceed to validation</span>
        <span class="reply" style="grid-area: 6 / 8 / auto / 10"><b>Validator to Bus</b> Required name missing</span>
        <span class="reply" style="grid-area: 7 / 6 / auto / 8"><b>Bus to Gateway</b> Validation exception</span>
        <span class="reply" style="grid-area: 8 / 4 / auto / 6"><b>Gateway to MVC</b> Propagate failure</span>
        <span class="reply" style="grid-area: 9 / 2 / auto / 4"><b>MVC to Client</b> Application-defined error response</span>
    </div>
</div>

## Local Spring dispatch

A direct bus call skips MVC, gateway policies and retry storage. The bus checks handler rules before interceptors. Jakarta constraints run before custom validators.

<div class="sequence" role="region" aria-label="Local Spring dispatch">
    <div style="--actors: 5">
        <strong>Caller</strong>
        <strong>Bus</strong>
        <strong>Pipeline</strong>
        <strong>Validators</strong>
        <strong>Handler</strong>
        <span class="call" style="grid-area: 2 / 2 / auto / 4"><b>Caller to Bus</b> dispatch(command)</span>
        <span class="call" style="grid-area: 3 / 4 / auto / 6"><b>Bus to Pipeline</b> Check handler access and enter chain</span>
        <span class="call" style="grid-area: 4 / 6 / auto / 8"><b>Pipeline to Validators</b> proceed()</span>
        <span class="call" style="grid-area: 5 / 6 / auto / 10"><b>Pipeline to Handler</b> After validation, invoke handler</span>
        <span class="reply" style="grid-area: 6 / 6 / auto / 10"><b>Handler to Pipeline</b> Return through chain</span>
        <span class="reply" style="grid-area: 7 / 4 / auto / 6"><b>Pipeline to Bus</b> Result</span>
        <span class="reply" style="grid-area: 8 / 2 / auto / 4"><b>Bus to Caller</b> Result</span>
    </div>
</div>

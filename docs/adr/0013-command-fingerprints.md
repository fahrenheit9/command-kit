# ADR 0013 — Fingerprint the submitted command data

**Status** · Accepted

## Context

Serializing a decoded command can omit write-only secrets, reorder sets, or
introduce constructor defaults. Storing that JSON can also expose input values.
An identical retry must survive a process restart and compatible model changes.

## Decision

For a keyed HTTP submission, fingerprint the parsed `data` object before binding
it to the command. Decode every request before submission. A replay skips business validation.
The host looks up the scoped retry key, checks the external command type and
compares the complete fingerprint. Headers, metadata, keys and type stay outside
the fingerprint. The authorization and atomicity rules in
[ADR 0010](0010-authorization-before-replay.md) and
[ADR 0004](0004-host-owned-storage.md) still apply.

### Version 1 input

Use compact UTF-8 JSON with Jackson 3's default JSON escaping and no host
serialization settings. Sort object names recursively in Java String order
(UTF-16 code units). Preserve array order and duplicates, even for Java sets.
Reject duplicate object keys when parsing. Ignore formatting whitespace.
String escapes decode to their characters. Preserve case, whitespace within
strings and Unicode composition. Include write-only inputs and explicit nulls.
Omission, null and an explicit default are distinct. Do not apply constructors,
trimming, case folding or other application normalization to this input.

Write integers in decimal. Write decimals using BigDecimal's string representation,
appending `E+0` for scale zero to preserve the decimal token kind. Thus `1`,
`1e0`, `1.0` and `1.00` differ. Both `0.1e1` and `1e0` encode as `1E+0`.
The distinction matters for a Java `Number` property that can receive an integer
or a BigDecimal. Numerically equal decimals with equal scale remain equivalent.
Changing the canonical encoding requires a new version. Keep regression vectors
when upgrading Jackson.

### Storage format and key ownership

- `v1:sha256:<hex>` is the default for non-sensitive inputs. Anyone with the
  digest can test guesses about predictable inputs offline.
- `v1:hmac-sha256:<key-id>:<hex>` uses a dedicated host secret for sensitive
  inputs. Use a random 256-bit key shared by all replicas and kept separately
  from stored results. The public ID contains 1–64 ASCII letters, digits,
  dots, underscores or hyphens. Both algorithms use 64 lowercase hex digits.

HMAC protects against offline guessing from the store alone. Both formats
reveal equality under the same configuration. Authorization, scoped keys and
replay-safe results remain necessary. Avoid keyed execution for responses
containing credentials. See the [OWASP storage guidance](https://cheatsheetseries.owasp.org/cheatsheets/Cryptographic_Storage_Cheat_Sheet.html).

## Consequences and migration

The Java store method signatures are unchanged. Recompile adapters against
`CommandSubmission.fingerprint()` in place of `payload()`. The fourth constructor
argument now takes a `CommandFingerprint`. Plain Java callers define stable
input bytes and must share the HTTP encoding if both paths share keys.
The String overload uses strict UTF-8 encoding and rejects unpaired UTF-16
surrogates. The byte array overload fingerprints the supplied bytes directly.

Persist `fingerprint.value()`, receipt and safe result atomically with the
business changes. Never persist the submission, command or input JSON for
comparison. Restore a stored value with `new CommandFingerprint(value)`.
Reject a missing, legacy, malformed, unsupported or mismatched fingerprint on
an existing key with `IdempotencyConflictException` (HTTP 409). Never treat it
as a miss. The value constructor rejects unsupported formats with
`IllegalArgumentException`, which the adapter must translate on a stored hit.

Drain the previous retry window before switching formats or keys, or keep old
reservations and reject those retries until expiry. Coordinate the switch across
replicas. Do not regenerate fingerprints from legacy command JSON because it may
already have lost inputs. Remove legacy cleartext according to retention policy.

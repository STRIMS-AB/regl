# regl-spec

The canonical, implementation-independent half of regl. Nothing in this directory
executes; it is the contract both engines are tested against.

| File | What it defines |
| :--- | :--- |
| `catalog.json` | Every validation rule, with `id`, `name`, `description`, `targetType`, `parameterType`. The rule set itself. |
| `transformations-catalog.json` | Every value transformation function (`lowerCase`, `upperCase`, `trim`, `prefix`, `suffix`, `replace`, `multiply`, `roundTo`, `toNumber`, `formatDate`, `default`, `constant`, etc.) grouped by category (`STRING`, `NUMBER`, `COERCION`, `TEMPORAL`, `COMMON`). |
| `i18n/<locale>.json` | Localized `name` / `description` / `error` per rule (under `rules`). |
| `conformance/cases.json` | Scalar fixtures: rule × parameter × value → expected verdict. |
| `conformance/document-cases.json` | Document fixtures: fields × documents, plus construction and formal-assembly pairs. |
| `conformance/document-expected.json` | The golden transcript every document case must produce, asserted by both engines. |
| `conformance/decode-cases.json` | Decoder fixtures: format × text → expected decoded tree, or a decode error. |
| `document-schema.md` | Normative spec for document-level validation, schema files, transformations, decoding, and the CLI. |

## Where a rule's `targetType` shows up

`targetType` is not only metadata — it drives three things at once, which is why
the typed builders cannot drift from the rule set:

1. The **scalar type guard** (§7 of `document-schema.md`): a value of the wrong
   kind fails instead of reaching a predicate that would cast it.
2. The **builder methods**: `string()` returns a builder exposing only `STRING`
   rules, `number()` only `NUMBER` rules, and so on. Adding a `STRING` rule adds
   one method to one builder.
3. `notNull`'s `ANY`, which is what lets it see a `null` at all — every other
   target type rejects `null` before the predicate runs.

## Adding a rule

1. Add it to `catalog.json`.
2. Implement the predicate in `regl-java`'s `RuleEvaluators.registerBuiltIns()`.
   That implementation is authoritative.
3. Mirror it in `regl-ts`'s `builtins.ts`.
4. Add i18n entries for all five locales, preserving `{value}` tokens.
5. Add fixtures to `conformance/cases.json`, including both sides and at least
   one `typeMismatch` case.
6. Run `mvn test` in `regl-java` to regenerate `RuleType.java` locally, then `mvn -Pci verify` (fails on staleness without regenerating it) and `npm test` in `regl-ts`.

## Not every rule is about a value's kind

`notNull` is the model for a rule that operates on presence rather than on a
type:

```json
{ "id": "notNull", "name": "Not Null", "targetType": "ANY" }
```

`ANY` means the type guard lets every kind through, including `null`, so the
predicate itself is what rejects the null. It is the only way a catalog rule can
operate on presence — which is why the document spec has no `required()` flag
that bypasses the catalog.

## Blanks, URLs and duplicates

Platforms answer these differently, so the answer is written here and not left to
`trim`, a URL class or a set. `cases.json` has an example of each line.

**A blank** (`trimmed`, `notEmpty`) is a character from U+0000 to U+0020: the
space, the tab, the line breaks and the other control characters there. No other
character is one: a non-breaking space (U+00A0), an em space or a byte order
mark counts as text.

**A URL** (`url`) is `http://` or `https://`, in any case, and then:

1. optionally a user and an `@`;
2. a host, which is never empty: a name or an IPv4 address without any of
   ``! $ & ' ( ) * + , ; = : % @``, or an IPv6 address in `[ ]`, without a zone.
   A name is not looked up, and numbers with dots are not checked as an address;
3. optionally a `:` and a port, up to 65535; the port may be left out after the `:`;
4. optionally a path that starts with `/`, a query after `?` and a fragment after `#`.

Nothing is repaired or trimmed first. These stand nowhere in a URL: control
characters, spaces of any kind, and ``" < > \ ^ ` { | }``. A `%` is followed by two
hex digits. `[` and `]` stand only around an IPv6 address, in a query and in a
fragment. Other letters and signs, such as `ü`, may be written as they are. So
`https://a.com/{id}` and `https://a.com/a b` are refused, and
`https://a.com/%7Bid%7D` is accepted.

**A duplicate** (`unique`) is an item that equals an earlier one in the same list:

- Values of two kinds are never equal: `1` is not `"1"`, and `null` equals only `null`.
- Texts are equal when every character is, so `a` is not `A`.
- Numbers are equal by value: `1`, `1.0` and `1e0` are one number.
- Lists are equal when they have equal items in the same order.
- Objects are equal when they have the same keys with equal values, in any order.
  A key with `null` is not a missing key.

Numbers are compared as the decoder delivers them. JavaScript has only 64-bit
floating point, so there two whole numbers beyond 2^53 can already have become the
same one; write such identifiers as text.

## Authority

`catalog.json` is the single source of truth for the rule set. `regl-java` is
authoritative for rule *semantics*; `regl-ts` must agree with it on every
fixture. See the root README for the full chain of authority.

A rule cannot be added here without a conformance case covering both its passing
and failing sides, or the predicate is unverified.

## Fixture format

`conformance/cases.json`:

```json
{
  "note": "...",
  "cases": [
    { "rule": "minLength", "value": 3, "input": "abc", "expected": true }
  ]
}
```

`expected: true` means the rule **passes**. Cases marked
`"typeMismatch": true` assert the stronger property from §7 of
`document-schema.md`: a value whose kind contradicts the rule's `targetType` must
**fail** in both engines — never coerced, never skipped, never thrown.

`refused` holds rules that cannot be used: a `pattern` outside the syntax both
engines share ([README](../README.md#pattern-semantics)), a `dateFormat` that is
too long. A field with one must not be built, and the error is `why`, word for
word.

## Document fixtures

`conformance/document-cases.json` describes whole documents rather than single
values: each case declares fields (a path, a `type` head, and a `rules` chain)
and runs several documents through them, with `strictCases`, `constructionErrors`,
`acceptedPathPairs`, `formalErrors`, `formalAccepted`, and `maxDepth` groups
covering the schema-construction side.

The expected outcome of every case lives in
`conformance/document-expected.json` — one row per (schema, document) pair,
holding `severity`, `kind`, `path`, and `rule`, and deliberately not `message`.
Both engines assert against that one file, so a behavioural difference between
them cannot be absorbed by updating a snapshot on one side.

Each engine can also regenerate the file: `npm run golden` in `regl-ts`, and
`GenerateDocumentGolden` in `regl-java`. Regenerating with either engine must
produce a byte-identical file; regenerate only to review a deliberate behaviour
change, and read the diff before committing it.

## Decode fixtures

`conformance/decode-cases.json` pins the document decoders (§13 of
`document-schema.md`): each case is a `format`, a `text`, and either the
`expected` decoded tree — written as JSON, which the document model expresses
exactly — or `"error": true` for a text that must fail to decode rather than be
best-effort recovered. It covers JSON, `.properties` (including the
dotted-key expansion and its escaping), and YAML.

The decoders are asserted wherever they are implemented — the core suites for
JSON and `.properties`, the `regl-cli` suite for YAML, and the site's suite for
the decoders its playground runs in the browser — so when the TypeScript CLI
arrives, its decoders must agree with these fixtures byte for byte.

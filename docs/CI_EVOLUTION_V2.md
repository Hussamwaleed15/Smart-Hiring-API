# CI Evolution V2

## Purpose

CI V2 replaces the skeleton-only route boundary with a trusted, incremental route policy. It does not authorize
product behavior by itself. A \`scope:*\` pull-request label only nominates a centrally defined scope. The trusted
authorizer binds that nomination to the immutable PR event, live issue ownership, expected PR author/title/base,
designated reviewer and an explicitly approved scope combination before route policy is evaluated.

The catalog records all 19 contract API routes plus the HTML dashboard. A \`planned\` catalog entry is documentation,
not authorization. Only routes referenced by an approved profile or scope are permitted.

## Authorization model

- A route-free candidate must exactly match an approved historical profile.
- A scoped candidate must equal one allowed base profile plus every addition required by all selected scopes.
- Missing additions fail; a scoped candidate cannot fall back to the skeleton profile.
- Unknown scope labels fail.
- Labels cannot self-authorize: collaborators with write access can apply labels, so label presence is never accepted
  without the trusted issue and PR identity checks.
- Future parallel work receives separate centrally controlled scopes. Valid combinations are explicit unions over an
  approved base profile; after integration, central CI maintenance records the new approved profile.
- Candidate copies of the policy, verifier, init script, or trusted test are not authoritative. CI uses the base
  checkout under \`trusted/ci\`.
The trusted init script also declares the verifier's Testcontainers dependencies; a candidate cannot make route
inventory compilation pass or fail merely by adding or omitting those libraries from its own build file.

The only bootstrap exception is the first infrastructure-only CI V2 pull request. Its changed paths are restricted to
\`ci/\`, this workflow and this document. Product paths cannot use candidate-supplied authorization or verification.

## Route evidence

The verifier combines two controls:

1. A source scan rejects unsupported registration mechanisms, including functional routers, custom handler mappings,
   raw servlet registration, and WebFlux routing.
2. For a route-bearing scope, a base-supplied Spring test runs against candidate production classes, inventories
   registered \`com.smarthiring\` MVC handler methods, and writes separate JUnit and JSON evidence.

Framework-owned mappings are excluded by handler package. An empty historical skeleton is qualified by the absence of
Spring mapping annotations and unsupported mechanisms plus the existing no-route regression test.

## Trust boundary and residual limitations

The workflow, policy, source scanner, init script and trusted test are trusted only when loaded from the protected base
checkout. GitHub event identities, merge parents, contract hash, wrapper hashes and retained artifacts remain part of
the evidence chain.

Candidate Gradle scripts and candidate application code still execute in the same runner process. They can influence
dependency resolution, test execution, the application context and filesystem. The injected source set, reserved task,
separate XML and JSON checks raise the cost of accidental or simple bypasses but do not provide absolute tamper
resistance against a malicious build. Fabricated XML is also possible for any process that can write the workspace.
Strong isolation would require building candidate artifacts in one restricted job and inspecting them in a separate
job/container with a read-only artifact, no candidate build execution and independently resolved trusted tooling.

For this academic repository, CI V2 therefore provides defense in depth and explicit evidence, not a sandbox security
boundary. Any change to build logic, test tasks, routing infrastructure or CI-sensitive files requires human review.
The workflow gives the GitHub token only to the trusted authorization step, then removes token variables before any
candidate build. Authorization context and candidate JUnit trees are hashed and checked for later mutation. These are
practical integrity controls, not proof that candidate-generated JUnit was honestly produced.

## Evidence and regression preservation

CI V2 retains:

- exact head and prospective merge identity checks;
- Java 21, Gradle 8.14.3 and wrapper integrity;
- fixed API contract hashing;
- clean build and required test identities;
- fail-closed JUnit failure/error/skip handling;
- repository hygiene and credential scanning;
- Flyway naming, fresh migration, upgrade, constraints, query plans and sentinel preservation;
- separate head and merge artifacts.

The policy format is extensible to future PostgreSQL, Redis, Kafka, frontend, SSE, concurrency, contract and
performance suites. Catalog presence must never be reported as executed verification.

## Scope authorization operation

The workflow has read-only contents, issues and pull-request permissions. Only labels beginning with \`scope:\` affect
route authorization. The first planned product scope is \`scope:issue-8\`. Its trusted definition binds Issue #8,
owner/author \`Hussamwaleed15\`, reviewer \`ahmedtaha808\`, exact title \`Hussam_#8\`, and an allowed base. The named
validation base is non-production and exists solely for disposable hosted qualification.

## Parallel development and promotion

- Each task receives a separate scope whose route additions and mandatory test identities are centrally reviewed.
- Only explicitly listed scope combinations are accepted; the expected route set is the union, so omitting a route
  already required by any selected scope fails.
- After a product route is accepted into main, central CI maintenance promotes that route into a new baseline profile
  and records the mandatory-test version transition. This policy-data update can batch accepted work; it does not
  require a separate infrastructure PR for every route.
- Historical branches keep matching immutable historical profiles. They do not gain later routes accidentally.
- Concurrent PRs qualify against their current base and prospective merge. A main advance changes the base/merge SHA
  and invalidates earlier merge evidence; GitHub must generate and verify a fresh prospective merge.
- A combined integration PR selects the centrally approved scope combination or a promoted profile; it may not drop
  any route or mandatory test inherited from that state.

## Hosted rollout

CI V2 must first be reviewed and merged as an infrastructure-only change. Hosted qualification should then run
disposable positive and negative fixture branches without merging fixtures. Only after those controls behave as
expected should product implementation begin.

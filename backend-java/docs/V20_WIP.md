# V20 office-PC checkpoint — 22 September 2026

Historical session-one checkpoint, superseded by the completed verification and
final artifact hash in [V20_RELEASE.md](V20_RELEASE.md) on 23 September 2026.
The pending work listed below records the earlier state, not current blockers.

Session-one checkpoint, **not a deployment approval**. Starting commit:
`82688749e18b2ee71b730aed857e1920756534d0` (`main`, remote `v1/main`).
The expected pushed WIP was present; fetch succeeded and committed HEAD matched
the remote. Implementation remains uncommitted in this checkout.

## Implemented and focused verification

- Eight-character password minimum (seven rejected); existing byte-limit and
  confirmation requirements retained.
- Mayor action/signature controls; submitted pay-allocation fields rejected.
- New approvals use `HR_DERIVED`. HR uses certified chargeable units for 7.C:
  sufficient balance means all paid and one full deduction; insufficient balance
  means all unpaid, zero deduction, unchanged balance. No partial split.
- Configured own-office Head routing, direct Mayor routing for the configured
  Head's own employee application, and fail-closed Mayor-own-leave submission.
- Commutation and abroad VL work through signing and Form 6 data; abroad requires
  location. Existing medical-certificate/affidavit upload and HR review work.
- Additive V20 changes allocation checks, direct-route revision/evidence checks,
  finalization checks and missing-Head Form 6 evidence. V1–V19 remain unchanged.
- Form 6 layout is unchanged. Repeated generation returns stored bytes/hash.
  The cross-version historical PDF preservation test is still pending below.

Latest command used local Java 21/Maven with the integration profile and only
`PasswordRulesTest,CertifiedPayAllocationTest` plus `V20WorkflowIT`.
**7 unit + 17 PostgreSQL cases passed; zero failures/errors/skips; BUILD SUCCESS.**
Fresh V1–V20 migration and Flyway validation passed in that final batch.
Local diagnostic log: ignored `.tools/v20-focused.log`.

Candidate executable JAR: `target/hrmis-0.0.1-SNAPSHOT.jar`.
Spring Boot launcher, Java 21 manifest and V20 entry checked. SHA-256:
`F690517718837BBB41CBE4AD0CB0BC721427A922FCAB22CF496C0D0C7546C32B`.
This candidate has not passed the full regression gate.

## Session two: remaining verification work

1. Preserve this WIP. Do not recreate the implementation or run the full suite first.
2. Update old regression expectations that intentionally described the former
   blocked abroad/commutation/insufficient-balance behavior. Preserve security and
   historical-policy coverage. Some shared approval fixtures now omit 7.C inputs;
   broader classes have not yet been run against that change.
3. Adapt migration fixtures that boot an older schema: the new JPA direct-route
   columns and new workflow writers require V20. Keep historical migration
   assertions; use genuine old-schema fixtures rather than weakening production
   validation or disabling evidence integrity to make the tests pass.
4. Verify populated V19 → V20, including old signed rows and stored PDF bytes/hash.
   Fresh V1 → V20 need not be rerun separately unless V20 changes.
5. Run the affected focused integration batch, then one full regression suite.
   The historical 804 baseline has **not** been reverified this session.
6. Rebuild/hash the final candidate if code changes; review diff and deployment
   readiness before any separately authorized LAN deployment.

## Environment and unresolved policy

Only the isolated repository-local PostgreSQL cluster on `127.0.0.1:55432` was used.
Its disposable `hrmis_v20_test` database was dropped and the cluster stopped after
verification. Runtime tools, credentials and logs remain ignored under `.tools`;
credentials are not in this document. Restart/recreate only this isolated test
database for subsequent tests. No active UAT database, services, network settings
or Oracle resources were touched.

Mayor-own-leave authority remains undefined. No partial split or mandatory sick
leave document thresholds were invented. Configurable document rules remain the
source of requirements. The existing 30-day accountability-clearance workflow
blocker remains; its obsolete “intake unavailable” wording was corrected.

Suggested final commit: `feat: complete V20 leave routing and unpaid finalization`.

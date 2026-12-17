# Portable Server Manager development checkpoint

Starting checkout: `1a28499f073609256c2dd1edbea4b0bd5250e0f9`, clean. It includes
the `f151367` leave-completeness checkpoint. Existing application code, migrations,
web UI, installed home services and UAT data were not changed by this checkpoint.

**NOT MANAGEMENT-READY.** This is an unfinished implementation checkpoint, not a
certified installer or a claim that the full requested batch is complete. The
development manifest sets `installerVerified=false`; setup refuses installation.
Do not flip that flag to bypass acceptance. No installer was executed on this PC.

## Implemented foundation

- Native .NET Framework Windows launcher compiled with the Windows compiler;
  it requests normal UAC and starts an internal Windows PowerShell WinForms GUI.
  No PowerShell commands are part of the intended operator flow. No execution-policy
  bypass, permanent policy change, UAC bypass or embedded credentials.
- Start/Stop/Restart controls, health-derived READY, bounded startup attempts,
  database-before-app startup, app/proxy/database stop order and app-only restart.
- Physical private-LAN IPv4 filtering and CIDR calculation; no fixed host/IP.
  Changed or ambiguous networks fail closed pending a proper selection workflow.
- Sanitized activity reuses the tested monitor projection and bounded tabs.
- Public-only certificate export; no CA or production key ships with the package.
- First-run setup draft with conflict checks, protected standard ProgramData
  layout, bundled components, restricted service identities, scoped HTTPS firewall,
  automatic services, bounded failure recovery and shortcuts. The draft is gated
  off until reviewed and tested. Failed setup keeps its files/data for inspection.
- Build script produces an ignored `dist/` runtime candidate, copying only binary
  runtime directories and SQL scripts, not existing data/config/logs/backups/ACME.
  It records source commit, dirty state, runtime version and payload hashes.

## Outstanding implementation — required before release

1. Finish/review/test first-run setup, account/bootstrap orchestration, public-root
   host trust, complete partial-install resume, adapter selection and uninstall
   retaining data. Replace placeholder generic error handling with safe actionable
   diagnostics. Verify service executables/paths/identities before control actions.
2. Integrate centralized branding into the Manager, backup overdue/failure warnings,
   runtime IP change handling and actual status-based Start/Stop button presentation.
3. Implement the requested fictional organization: three ordinary offices, three
   heads, six regular employees, two SB users, SB Secretary, Mayor, Vice Mayor,
   HR and Admin. Never distribute a copy of the current UAT database.
4. Implement distinct Mayor/Vice Mayor approval forms/queues, explicit SB routing,
   audited time-bounded Mayor delegation, immutable exercised-authority snapshots,
   revocation/expiry and early no-self-approval configuration checks. These backend
   changes are NOT implemented here and need their own reviewed additive migration
   and focused/regression verification. Preserve all historical evidence.
5. Complete all eighteen requested routing acceptance cases, package integrity
   coverage for launcher/scripts as well as payload, release provenance, and a
   final approved artifact. No new package was deployed to home UAT.

## Blind installation test — not yet performed

Use a separate Windows 10/11 x64 PC or isolated VM with a different hostname,
LAN address and installation path context. No source checkout, Git, Maven or
development JDK may be present. Record the VM/PC identity and prerequisites.

Give a nontechnical tester only the finished package and this instruction:

> Open HRMIS Server Manager and make the HRMIS server ready.

Observe without coaching. Record each confusion as a usability defect. Require:
double-click entry point, normal UAC, successful setup, Start Server, actual READY,
copy/read URL, trusted HTTPS login on an approved client, sanitized live activity,
confirmed stop without data deletion, and restart. Record elapsed time, prompts,
device/browser, results and defect references. No pre-marked passes.

Separately verify PostgreSQL/app only loopback, HTTPS only approved subnet,
correct service identities/recovery, no overwrite of another PostgreSQL instance,
conflicting-port refusal, safe rerun, failed-setup preservation, and uninstall
retaining data. Verify no packaged private data or keys and no raw secret output.

## Power recovery test — not yet performed

With approved backup available, perform normal Windows shutdown/restart, not a
forced power cut. Do not open the GUI until services have had time to initialize.
Verify automatic service startup and application/database/HTTPS readiness, then
open Manager and verify STARTING/READY accuracy. Check client HTTPS and persisted
fictional evidence. Record timings and service states. GUI closure must not stop
the services. Abrupt power-loss recovery remains a separately authorized test.

## Test/build evidence

- Manager core: 19 non-mutating checks passed.
- Existing monitor: 17 projection/secret filtering/bounded feed checks passed.
- Production configuration: 24 tests passed, zero failures/errors/skips.
- Java 21 executable package: BUILD SUCCESS.
- Launcher C# compilation and PowerShell syntax checks passed.
- Focused web UI integration: 5 tests passed, zero failures/errors/skips. Initial
  runs failed on test-cluster connection configuration (port/database); the final
  run used isolated schemas in the existing test cluster's maintenance database.
- No full historical regression run: application backend has not changed here.
- Separate-machine install, human blind test and reboot recovery are untested.

Candidate directory: `dist/HRMIS-development-20260928045523` (ignored).
It is not an approved release. Its base is the starting commit plus this reviewed
working tree; the dirty flag is intentional.

App JAR SHA-256:
`554D3B2E6E45836BAC80747A31374751C512F99241253FFA0C31BA7A86AB2246`

Launcher SHA-256:
`711B9913D6D70CFDBAB0D5BBD00AAFF2D21101B5DA4F888FC5E8966A9AB2E90E`

Oracle, public DNS and real production data remain outside this work.

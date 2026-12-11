# Waiting for TopLogic

Gaps of the React UI (`ehome/src/main/webapp/WEB-INF/views/`; paths below are relative to the app module `ehome/` unless they name `ehome-virtual/`) and
workarounds in the ETS import, that the TopLogic version in use (8.0.0-alpha13.838) cannot close yet.
Check each item when upgrading TopLogic (an upgrade happens only when the user asks for one). Every
entry names its TL ticket and what to remove once the engine covers it; a gap whose workaround would
not be minimal is left visible instead.

State of the upgrade to 8.0.0-alpha13.838 (2026-12-05; the builds 835, 836 and 838, their tickets and
migration notes from the release pages `PREVIEW/TL_8.0.0-alpha13.835`, `.836` and `.838` of
`TopLogic/tl-engine-7`). Breaking changes adapted:
- a composition part no longer delegates to its container by default (TL #30641): every part type of
  E-Home names `<access-parent><container/></access-parent>` in `ehome.security.config.xml`, by the
  entry of its type or of the most general generalization whose specializations are all parts (90
  entries for 153 types); the self-deciding types (the project, the five roots of the shared data,
  the controller) are unchanged;
- the tokens and the OAuth authorizations of the agent endpoints name the tool groups the client may
  use (TL #30617): `<oauth-access-token-authentication>` of `/mcp` has `scope-prefix="agent-endpoints:"`,
  `tl-oauth-server` is in the `minimum-modules` of the migration service (its first migration deletes
  the authorizations of before; the engine deletes the tokens of before), the tests create their
  tokens with the groups the account's roles offer (`AgentEndpointPermissions`) and approve an OAuth
  client with the offered scopes; `doc/ai.md` and `doc/agent-access.md` name the settings tab
  *Connected applications*;
- a model reference names provider and model in one value (TL #30466): `getDefaultModel()` is a
  `ModelRef`; `tl_ai_default_model` without a provider stays valid while one provider offers the model;
- the engine no longer ships the password of the development database (TL #30335): `devel-secrets.xml`
  reads `h2_passwd` from `~/.top-logic/secrets/` (or the variable); a `tmp/` created before has the
  former default `password` there, a new one is created without a password. The Debian package and
  the tests are not affected (their own secret, fresh databases).
Checked and not applying: `auto-upgrade` `prevent` (TL #30419), the rights and runs of AI agents (TL
#30493, #30497, #30515, #30516, #30607; E-Home's agents and skills are configured, `tl.ai.core:Agent`
and `Skill` stay internal), the user menu (TL #30616), the safe area of the shell (TL #30588),
`SafeHTML` (TL #30604, only a test calls it), the functions of the developer docs (TL #30645), the
login and the reset (TL #30039), literal and encrypted secrets (TL #30335), saved service
configurations (TL #30431), Bedrock (TL #30470), the shipped skill names (TL #30618; `Administration`
uses `filterSecurity` on purpose, for the discoverable controllers), LDAP (TL #30690).
Shipped, and their entries removed:
- a tree table rebuilt by an input opens the nodes above its kept selection (TL #30217): the switch
  "Structure" of `projects/devices.view.xml` no longer rewrites the selection, the drop writes it once;
- adding to a reference in the XML import is linear (TL #30601): nothing to undo;
- claude.ai signs in at the MCP endpoint (TL #30602): nothing to undo.
Still open: TL #29797 (in part), #29884, #30048, #30105, #30311. Corrected afterwards from Trac:
TL #29885 was closed as fixed by TL #30025 (8.0.0-alpha12.817; the hide/disable decision follows
the access parent), its entry is removed; TL #30633 was closed as wontfix in favor of `<data-grid>` (TL #30666, not yet shipped).

Before (8.0.0-alpha13.833, 2026-11-28; the build's tickets from the commits between
the tags `PREVIEW/TL_8.0.0-alpha13.823` and `PREVIEW/TL_8.0.0-alpha13.833` of the engine's GitHub
mirror, the Gitea release page being reachable only from the office, the status confirmed in Trac).
Breaking changes adapted: the Java packages of the AI modules are `com.top_logic.ai.*` (TL #30375, the
imports of `de.haumacher.ehome.ai` and the class names in `ehome.ai*.config.xml` and
`ehome.security.config.xml`); the chat has no `<chat-rail>` any more (TL #30568): the dock of
`app.view.xml` stands in a `<split-panel>` with a `<side-rail>` whose section "presented" holds the
`<presentation-pane>`, and `<data-list>` has no `collapsible`; the variants of `<text>` are the type
scale of the design system (TL #29660: `caption` is `label`, `label` is `label-strong`, `title` is
`heading-sm`); the access tokens of the agent access and of the MCP endpoint are one kind,
`tl.accounts:AccessToken` with permissions (TL #30367): E-Home's grants and role rule of
`tl.agent:AccessToken` are gone, the agent tokens of before (`tlagt_`) are deleted by the engine's
migration and issued anew in the settings (`doc/agent-access.md`, `bin/ehome-agent.py`), the MCP tokens
keep working with the permission `agent-endpoints`, and a test creates its token with that permission.
The engine's migrations delete the table of the cookie pools themselves now (TL #30357; E-Home's
migration `Ticket_30357_Drop_cookie_pool` stays, a database it ran on is left as it is). Replayed on a
copy of the development database of 8.0.0-alpha13.823: the migrations of `tl-ai-core`, `tl-element`
and `tl-layout-view-agent` without an error, a second start without a pending migration, a recovered
table or a model upgrade.
Shipped, and their workarounds removed:
- enumeration values readable without a grant (TL #30275, #30437): the security parent rule
  `ehomeRootForClassifier` and the grant on `tl.model:TLClassifier` are gone,
  `TestAccessRights.testClassifiersReadable` stays;
- a role query after a change of the roles on H2 (TL #30313): `testMembersSeeEachOther` asserts
  `isDiscoverAllowed` after the removal again;
- the columns of a table follow the roles of the user (TL #30314): the project list of
  `projects/overview.view.xml` is a table again, without the switch on the number of projects (and
  without the texts for no project or no match, the table having no empty state);
- the descriptions of the options of a select (TL #30290, which closed #30406 as a duplicate) and the
  help of a `<value-input>` (TL #30289): "New devices only" of the scan dialog explains itself, the
  tooltip of "Scan" says what the command does;
- the Java name of an attribute (TL #30446): `ehome.physical`, `ehome.datapoint` and
  `ehome.zigbee.catalog` have their bindings, `Device#lastModified`, `DatapointTypes#types` and
  `ZigbeeCatalog#types` their `<java-name>`, and the calls on their types use the generated accessors
  (haumacher/ehome #198);
- the generated interfaces on form buffers and drafts (TL #30447): constraints, options functions and
  the rule and preset drafts use the typed accessors; the `[migrate]` section of
  `name-access-inventory.txt` is empty;
- the composition descendants in TL-Script (TL #30192): `SharedObjects` is gone, the partition of
  the parts of an application program is declared in `etsImporter.xml` with `objectDescendants`;
- a write in its own transactions as a tool (TL #30531, closed invalid with the engine's way):
  `readOutDevice` and `takeOverSnapshot` are `DATA_WRITE` tools, the take-over records the revision of
  the outermost commit as the device's download state in an after-commit action (`ReadBack.takeOver`);
- the OAuth sign-in at the MCP endpoint (TL #30274, no workaround before): `tl-oauth-server` and
  `tl-oauth-server-view`, `<oauth-access-token-authentication>` before the personal access tokens,
  the server card and `llms.txt` (`doc/ai.md`, `doc/debian.md`);
- nothing to remove: the startup actions of a migration whose start failed run at the next start
  (TL #30509, which took up #30510; `Issue_203_Device_numbers` stays, as migrations do), a declared
  grouping by a withheld column (TL #30530), an abstract class created by
  a migration (TL #30408), the startup messages through the logging (TL #30407), the model catalog read
  as a stream and fetched only when `tl_ai_fetch_model_catalog` is set (TL #30443; E-Home does not set
  it, the bundled catalog serves).
Still open: TL #29884, #29885, #30048, #30105, #30217, #30311; filed: #30601, #30602.

Before (8.0.0-alpha13.823, 2026-11-15; the build's tickets from the commits between
the tags `PREVIEW/TL_8.0.0-alpha12.820` and `PREVIEW/TL_8.0.0-alpha13.823` of the engine, confirmed in
Trac). Breaking changes adapted: a `ModificationListener` receives the pending changes as one
`PendingChanges` (TL #30225); a `JobMonitor` declares a point of no return (`uncancelable()`, TL #30250).
Shipped, and their workarounds removed:
- the jobs (TL #30196, #30250 with #30193, #30194, #30195, #30249 as duplicates): `Uninterruptible` and
  its catch-up of the window are gone, the bus accesses are interruptible sections of the job's
  `CancelScope`, the imports, the update from ETS, the scan and the read-back declare their point of no
  return before their commit, a cancelled multi-file import reports the files saved in `<on-cancel>`,
  the password dialogs run their job themselves, an ended job is dismissed by its display;
- the AI modules: the Claude 5.5 models and Haiku's thinking in the catalog (TL #30251, the model
  overrides are gone), `tl-ai-core` without Playwright (TL #30253, the exclusion is gone), no pre-commit
  guard of agent turns (TL #30255, `NewPartsSecurityContextFactory` is gone; each writing tool checks the
  project), the commit message of every writing tool (TL #30276), the MCP tool list per caller and the
  path with a slash (TL #30252), the message of a missing key (TL #30254);
- the coverage analysis counts the security root for the Create of a project (TL #30312, the rule
  `ehomeInstallerOnOwnedProject` is gone);
- views: the sidebar entry "Discover" withheld by a visibility condition (TL #30258, which closed
  TL #30310), the icons of a program in the options of a choice and as the icon of a tree node
  (TL #30316), the button of a parameter dialog labelled with the manufacturer's text (TL #30321), the
  breadcrumb following a rename (TL #30315);
- the observation of the agent access with stable ids (TL #30200, `doc/agent-access.md`), the module
  shutdown robust against a failing class load (TL #30191).
Still open: TL #29797 (closed, shipped in part), #29884, #29885, #30048, #30105, #30192, #30217,
#30274, #30275 (in testing), #30311, #30313, #30314.

Before (8.0.0-alpha12.820, 2026-11-11; its tickets are on the Gitea release page
`PREVIEW/TL_8.0.0-alpha12.820` of `TopLogic/tl-engine-7`): the fixes of TL #30201 and #30205 shipped.
Removed: `de.haumacher.ehome.etsImport.ConstraintVeto`, its test, the catch in `ImportJobs#importFile`
and the message `ERROR_IMPORT_CONSTRAINTS__FILE_PROBLEMS` (#30201: a failed job shows the problems of
a constraint veto as its error details, `CommandErrors.messages`; the tests that name the problems of a
refused commit read them with `CommandErrors.text`); `readonly="true"` of the derived columns of
`device-templates.view.xml` (#30205). The breaking changes of the build (#30167, #30205's
`DynamicVisibility`, #30207) touch no code of the app. TL #30196 is closed, and #30191, #30200, #30250
(which absorbed #30193, #30194, #30195 and #30249 as duplicates) and #30251 to #30255 are in testing,
but none of them is in 8.0.0-alpha12.820: their workarounds stay until the next upgrade. Still open:
TL #29884, #29885, #30048, #30105, #30192, #30217.

Before (8.0.0-alpha12.819, 2026-11-10): the fixes of TL #30211, #30214, #30215, #30216
and #30218 shipped. Removed: the tooltip rule of `style/ehome.css` (#30214); the own sub-session of
`de.haumacher.ehome.job.Uninterruptible` (#30216: `JobRunner` runs the body in a sub-session derived
from the window, `ThreadContextManager#inDerivedContext`; the body's thread of `Uninterruptible.run`
stays in it; the catch-up of the window stays, now for TL #30249, see below); the `Committable` of
`IdRenames`, whose messages are now an `AfterCommitAction` registered on the `CommitActions` the `ModificationListener` receives (#30218,
a breaking change of `ModificationListener`, adapted in `ProgramChanges` as well). The structure of
the device tree is remembered per user (`personalize="true"`, #30215), and "Neu › Linie" is hidden in
the structure "Gebäude" (#30211). TL #30201 and #30205 are closed, but their fixes came after the
build of 8.0.0-alpha12.819 (no `jobErrorDetails`, no `DynamicMandatoryConstraintCheck` in its jars):
their workarounds stay until the next upgrade. TL #30200 (in testing) is not in 8.0.0-alpha12.819
either. Still open: TL #29884, #29885, #30048, #30105, #30191, #30192, #30193 to #30196, #30217; new: #30249.

Before (8.0.0-alpha12.817, 2026-11-06): the fixes of TL #30086, #30088, #30125,
#30127, #30134, #30139 and #30140 shipped, and their workarounds are removed (`<unless-known-program>`
with `TranslationsImport#importBaseTexts`, the 60 s check of `MonitorSource`, the redirect case of
`bin/ehome-agent.py`, `HISTORY_ARCHIVES_NOT_MANUAL`, the unit in the label of a block parameter).
TL #30087 was closed as invalid (TL-Script can walk the composition of an object through the model);
the walk works but is too slow, so `SharedObjects` stays (see below). Breaking changes adapted: the
sidebar's `<separator>` is gone (TL #30044), the items of `app.view.xml` stand in the shell's
`<section id="application">`; a command the user can run on no object is hidden instead of disabled
(TL #30025), which `TestAccessRights` now expects for a viewer and an account without an E-Home group.
TL #30031 migrates the link tables of an existing database at the start. TL #29884, #29885, #30105 and
#30048 are open (checked on 8.0.0-alpha12.817).

Before (8.0.0-alpha12, 2026-10-30): the fixes of TL #29798, #29812, #29814, #29869, #29872 to
#29874, #29876, #29877, #29880 to #29883, #29886 to #29896, #29898, #29973 to #29983 and #29990
shipped; TL #29899 is closed as wontfix. `parameterValueType` (TL #29798) stays: the options,
constraints and visibility of a parameter value call it because it reads the values entered in a
form, which the derived `valueType` does not.

## ETS import: workarounds for the XML import (TL #29797, #30087, #30192)

The ETS import (`de.haumacher.ehome.importer`, `etsImporter.xml`) has handlers of its own for what
the engine's XML import (`com.top_logic.xio`) cannot express without restating the model. Since
alpha12 it uses `<set-translation>` for the texts, merged `<switch>` cases, warnings on unknown
elements (every construct deliberately not modeled is declared with `<skip-deep/>` at its place) and
adds to set references directly. What stays:

- A known application program gets the texts of the languages it lacks (haumacher/ehome #38) through
  `<unless-known>` with `<update>` and `<update-known>` (TL #30086): the text handlers of the
  program's elements are `<group>`s of the creating section, applied to the known descendants by
  their IDs. Two small handlers of the app stay, as the record of the languages is the app's
  (`ProgramLanguages`): `<known-program-texts>` (`KnownProgramTexts`) decides in the `<update>`
  whether the program lacks the file's language and records it (the engine's `condition` could
  decide, not record), and `<program-imported>` (`ProgramImported`), the last handler of a new
  program, records its language and decides the held-back warnings about hidden parameter values
  (`HiddenProgramValues`, haumacher/ehome #83). Nothing to undo.
- The parts of an application program, about ten thousand reached through 24 composite references of
  `ehome.operational`, are looked up per program: an inner `<resolve-existing>` of `etsImporter.xml`
  with the program ID at the start of a part's ID as `partition` (TL #29975) and the program's
  `objectDescendants` as `objects` (TL #30192, shipped in 8.0.0-alpha13.833). It replaced
  `SharedObjects`, an `IdLookup` of the app walking the composition in Java (the plain-TL-Script recipe
  of TL #30087 had made the suite 136 s instead of 89 s). The app's suite is as fast with it: 217 s
  against 224 s with `SharedObjects`, the mean of three runs each, back to back on a machine loaded by
  other builds (TestRoundTrip#testDemo 10.8 s against 12.6 s). Nothing to undo.
- `<versioned-master-data>` (`VersionedMasterData`, `MasterDataUpdates`, `ObjectMerge`) imports a known
  mask version as a transient candidate (`JoiningModelBinding#setTransient`) and, at the end of the
  import, updates the known one in place from it (newer master data) or compares and warns (older or
  the same). The engine has no import of an element into a transient candidate of a known object
  (TL #29797, shipped in part).
- `<translations>` (`TranslationsImport`) reads the `Languages` sections: the attribute a translation
  goes to depends on the type of the object (`Text` is the description of a parameter, the name of a
  variant), and a translation of a known program sets only the languages it lacks (#38).
- `<set-translation>` names the fallback language as `default-language="en"` instead of reading the
  application's fallback language.
- An unset boolean reads `false` on stored and transient objects alike since TL #29883; the Zigbee
  import (`ZigbeeImport#set`, `ZigbeeCatalogJson`) still treats a missing flag of an export (`null`)
  as the stored `false`, which is the format's meaning, not a workaround.
- Deleting the parts the import drops one at a time was slow (the referrer scans of TL #29876, since
  fixed); `MasterDataUpdates` deletes them in one `deleteAll`, which stays the cheaper way. The tests
  still avoid deleting shared data (`TestRoundTrip` runs first, `SharedData.resetMaskVersions` updates
  in place).

## Memory of a product import committed step by step (TL #30311)

The import of a product file commits the shared data and then each application program in a
transaction of its own and holds the objects of earlier steps only by their keys (haumacher/ehome
#160, `ImportSteps`, `JoiningModelBinding#release`). The database still keeps every imported object
in memory until the import ends: the association caches an import fills while it creates objects
(TL #11817 keeps them after the commit) hold their targets strongly, and the cache of the
manufacturer's programs (`Manufacturer#programs`, an `IndexedLinkCache`, held by the cleanup action of
the newest `UpdateChainLink` and by the manufacturer while the next program is imported) reaches
every program, whose own caches reach all its parts. Measured with Theben's complete database
(119 programs, 350 MB of XML): about 1.7 GB live at the end of the import with `-Xmx2g` (it fits; in
one transaction it did not fit 4 GB). There is no API to drop the caches of an object, so there is no
minimal workaround; a larger database may not fit 2 GB.
**When fixed/available:** (caches of committed objects releasable, or held through keys) nothing to
remove; measure the Theben import again (its peak should stay at the size of one program).

## Single branch (TL #29876, #29877)

E-Home runs without branches: `top-logic.singleBranch.config.xml` (from tl-core) in
`WEB-INF/conf/metaConf.txt`. Since alpha12 it only sets `multiple-branches="false"`, and H2 databases
switch to the key layout `branch-last` automatically; a database created with branches has its
branch columns removed at the start when it holds only the trunk. The developer article of TL #29877
describes the persistency configuration.

**On the next upgrade:** nothing to undo.

## Live sources of a view

The group monitor (`projects/monitor.view.xml`, `de.haumacher.ehome.monitor.MonitorSource`) stays
attached to the bus while a window that showed it is open, also while the window hides its view:
since TL #30088 (documentation of `ChannelSource`) the window is its sub-session, and a
`SubSessionListener` of the sub-session releases the monitor when the window is torn down or the
session ends; the 60 s check of the window registry is gone. The simulation (`SimulationSource`) and
the Zigbee tab (`ZigbeeSource`) only listen while their view is displayed and need no such hold.

The virtual device (`ehome-virtual/src/main/webapp/WEB-INF/views/virtual/virtual-device.view.xml`):
its status and the number of services recorded change while a programming tool downloads into it,
but the recorder tells nobody of a change. The view recomputes them when it is displayed and on its
"Refresh" command. A change notification of the recorder would let a source channel follow it (an
app change, no engine gap).

## Access coverage of engine modules (TL #29884)

The engine ships model modules whose types have no complete access definition: at the start of
E-Home, `SecurityCoverageCheck` reports engine types of 15 modules (`Contacts`,
`SearchExpressionStructure`, `SecurityStructure`, `Tag`, `mandatorStructure`, `orgStructure`,
`tl.accounts`, `tl.comments`, `tl.contact.ui`, `tl.core`, `tl.folder`, `tl.model`, `tl.reporting`,
`tl.search`, `tl.units`; e.g. `tl.accounts:Group`, `tl.model:TLClass`: no role source and no read
grant). An application that switches `TestSecurityCoverage` on fails on them although it does not
grant them to its users.

Workaround in `WEB-INF/autoconf/ehome.security.config.xml`: `SecurityCoverageCheck` excludes these
15 modules.

Still open, checked on 8.0.0-alpha13.838.

**When fixed** (the engine covers or marks its own modules, or the check can be limited to the
application's modules): remove `excluded-modules`.

## A refused submit leaves its input editable (TL #30105)

The `<access>` check of a command decides the state of its button (TL #29856); the `<on-submit>`
command of a `<value-input>` has no button, so a refused check leaves the input editable and reports
the refusal only after the submit. Workaround in `projects/device-item.view.xml`: a device's parameter
inputs switch to their read-only form with `!canWrite($device)`, repeating the `<access>` check of
their `<on-submit>` (haumacher/ehome #65).

Still open, checked on 8.0.0-alpha13.838.

**When fixed** (the input follows the state of its submit command): remove the `!canWrite($device)`
case of the input kind in `device-item.view.xml`.

## No at-rest encryption out of the box (TL #29899, wontfix)

The secret of an enrolled controller (haumacher/ehome #54) must be readable by E-Home to check the
controller's HMAC, so it cannot be hashed. TopLogic's `EncryptionService` needs a key set up per
installation, and the engine will not provide an attribute storage that encrypts with a key of its
own (TL #29899, wontfix). The secret is stored as is in the hidden attribute `Controller#secret`
with a read grant without roles (only administrators read it through the model), like the controller
token.

## Agent access (TL #30048)

E-Home depends on `tl-layout-view-agent` (`doc/agent-access.md`). Since TL #30125 a request without a
valid credential is answered with 401. TL #30048 collects the unbuilt parts of the design that matter
for an installation in the cloud, without a workaround in the app: every logged-in account may issue
a token (an agent then acts with that account's rights, no more); there is no MCP wrapper (hence
`bin/ehome-agent.py`). Since 8.0.0-alpha13.833 (TL #30367) the token is an access token of the
application with the permission to observe or operate the user interface, and an admitted request
records its use at most once a minute. Still open, checked on 8.0.0-alpha13.838.

**When fixed:** decide whether E-Home restricts issuing tokens (e.g. to `ehome.Installer`) with the
rule the module offers, and replace `bin/ehome-agent.py` by the MCP wrapper.

## A grid of views whose rows and columns follow data (TL #30633, TL #30666)

A parameter block laid out as a table (haumacher/ehome #232) shows a computed grid: rows and columns
with headers from the program, each cell the editing view of a placement (`device-item.view.xml`).
The view layer has no such element: `<table>` cells take only a display, `<columns>`/`<grid>` cannot
follow data. Workaround: nested `object-list`s in `projects/device-table*.view.xml`, styled as a CSS
table by `.ehomeTable` in `ehome.css` (wrappers `display: contents`, scoped with `@scope … to
(.ehomeTable__cell)` so that a table in a cell, a block in a cell of a grid, haumacher/ehome #239,
keeps its own boxes). The column widths of the program (`TableColumn#width`) are stored and exported
but not applied.

TL #30633 was closed as wontfix (2026-12-02) in favor of `<data-grid>` (TL #30666, in testing, not
in 8.0.0-alpha13.838, which has only `<kanban-board>`): rows and columns from expressions with
`row-label`/`column-label`, an object's cell from its `row` and `column` functions, and a `<card>` of
any views per object, created like the items of an `<object-list>`. A placement of the block is then
one card holding `device-item.view.xml` (a table in a cell, haumacher/ehome #239, included).

**When available** (the upgrade that brings TL #30666): replace the four `device-table*.view.xml` by
one `<data-grid>` (rows and columns of `deviceTable`, one card per placement) and remove the
`.ehomeTable` rules from `ehome.css`. Check then: the widths of the program (`TableColumn#width`; the
grid divides the width equally), the number of cards the headers show, and that `hide-empty-rows`/
`hide-empty-columns` match the hidden rows and columns of the program.

## The annotations of a model element in a table cell (TL #30728)

A table showing model elements with their attribute `annotations`, such as a result of the script
console listing types or attributes, shows "Annotations can only be edited on a model element, but
the field is a com.top_logic.layout.form.model.AbstractFieldModel" in that column: the engine's
editor of annotations (`AnnotationsFieldControlProvider`, registered for `tl.model:TLAnnotation`)
needs the form field of an object and refuses the display of a value in a cell. No workaround in
E-Home (an engine page; E-Home shows no annotations of its own).

**When fixed:** nothing to remove; check that the script console shows the column.

## The reason of a disabled command on the page of secrets (TL #30729)

On the engine's page *Administration › System › Secrets*, which the Debian package uses to set a
provider key (haumacher/ehome #243, `doc/debian.md`), the disabled commands "Set secret" and
"Remove secret" show one sentence listing every possible reason (no name, an override, no writable
store, a store in front holding the name) instead of the one that applies, e.g. that the key is set
in `/etc/ehome/ehome.env`. The service knows it (`SecretStoreService#storeProblem`). No workaround in
E-Home (an engine page).

**When fixed:** nothing to remove; check that a key in `ehome.env` disables "Set secret" with the
reason that the environment holds the name.

## The assistant's model tools mislead a smaller model (TL #30795, #30796, #30797)

With a smaller model (GLM-5.3-Flash) the assistant failed the question who works in the user's
projects, through three defects of the engine's tools: `getInstance` silently leaves out the members
the user sees only by attribute grants, which `query` lists (TL #30795); the cut in the middle of a long
tool result drops whole modules from `outlineModel`, here `ehome.project` (TL #30796); `searchModel`
finds nothing for several words that each find a hit (TL #30797). No workaround in E-Home beyond the
assistant's prompt (`ehome.ai.config.xml`), which names the qualified member attributes of a project.

**When fixed:** nothing to remove; ask the question again with a smaller model.

## The assistant's dock has a fixed size (TL #30799)

The docked assistant (`<chat-dock>`) opens as a card of at most 1100 × 800 px without a handle to
resize it and without a size option. No workaround in E-Home (an engine control).

**When fixed:** nothing to remove; check that the dock can be resized and keeps its size.

## The assistant shows no token usage without a price (TL #30800)

A run of the docked assistant shows its cost only for a model with a price; for the local
(OpenAI-compatible) model it shows nothing of its input, output and cached tokens, though the run
records them. No workaround in E-Home (an engine control).

**When fixed:** nothing to remove; check that a run of the local model shows its tokens.

## The chat page reads the chats and memories over all accounts (TL #30818)

`tl-chat/albert.view.xml`, which the dock embeds, lists the chats of the account as
`all(AgentSession)` filtered by the owner, and the memories as `all(UserMemory)` the same way: the
cost grows with the chats of every account (haumacher/ehome #172). Workaround: E-Home's overlay of
the page replaces the `rows` of the list `chats` (`config:ref="chats"`) with the read backwards
from the account, otherwise the engine's expression (`TestTenantLookups#testChatRail`,
`TestUserProjects#testNoViewScansProjects`). The list of the memories has no id and stays as the
engine has it.

**When fixed:** remove the `<data-list config:ref="chats">` from E-Home's `tl-chat/albert.view.xml`;
add `tl.ai.execution:UserMemory` to the types per account of `testNoViewScansProjects`.

## A derived field of a form shows a stale value (TL #30819)

The timeline's "Days without switching" (`RuleTimeline#unplannedDays`, haumacher/ehome #251) is
computed from the days of its plans; after a plan is saved, the timeline's form in display mode
keeps the old value until the rule is selected again or the page reloaded. No workaround.

**When fixed:** nothing to remove; check that the field follows a change of a plan's days.

## Weekdays in random order (TL #30820)

An unordered multiple reference to an enumeration (the days of a day plan `TimelinePlan#days`, the
days of a schedule entry) shows its values in any order ("Samstag, Mittwoch, Montag") instead of
the enumeration's. No workaround.

**When fixed:** nothing to remove; check the plans' "Weekdays" and the schedule entries' days.

## A value refused in an in-place table cell is lost without a reason (TL #30821)

The grid of a rule's decision table (haumacher/ehome #249, `rules.view.xml`) is edited in place. When the model's constraint refuses a cell value, the engine shows "Speichern nicht möglich. Wertüberprüfung fehlgeschlagen." with an empty list, and the typed text is lost. Workaround: the syntax check of a decision cell (`DecisionCondition#text`, `DecisionValue#value`) is a warning, not an error. The cell keeps what was typed and shows its problem (tint and tooltip, `DecisionTables#fieldProblem`). The image refuses the table anyway.

**When fixed:** the syntax of a cell may become an error again (`<rule-constraint syntax="true"/>` on both attributes, and the `isCell` branch in `DecisionTables#fieldProblem` goes).

## Upstream tickets to follow

- TL #29797: see above (XML import into a transient candidate; `<versioned-master-data>`).
- TL #29884: see above (access coverage of engine modules).
- TL #30105: see above (a refused submit leaves its `<value-input>` editable).
- TL #30048: see above (agent access: the follow-ups of the module).
- TL #30311: see above (memory of a product import committed step by step).
- TL #30666: see above (`<data-grid>` replaces the grid of parameter blocks).
- TL #30728: see above (the annotations of a model element in a table cell).
- TL #30729: see above (the reason of a disabled command on the page of secrets).
- TL #30795, #30796, #30797: see above (the assistant's model tools mislead a smaller model).
- TL #30799: see above (the assistant's dock has a fixed size).
- TL #30800: see above (the assistant shows no token usage without a price).

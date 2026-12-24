# The assistant and the MCP endpoint

E-Home has an assistant: a chat docked over every page, answered by an agent of the TopLogic AI
modules (haumacher/ehome #126). External agents - Claude Code, Claude Desktop - work with E-Home
through its MCP endpoint with the same tools and rights (haumacher/ehome #129). E-Home's own tools
and skills for buildings, devices, parameters and wiring are those of haumacher/ehome #127 (below);
rules, functions, schedules and pages follow in #128.

## What is in the app

- **Modules** (`ehome/pom.xml`): `tl-ai-core` (agents, providers, tools, security), `tl-chat` (the
  chat), `tl-ai-mcp-server` (the MCP endpoint), `tl-oauth-server` and `tl-oauth-server-view` (the
  OAuth sign-in at the endpoint, its consent page and the list of the authorized clients). Not `tl-ai-views` (agents rewriting views have no
  place in an end-user product) and not A2A.
- **The chat** (`WEB-INF/views/app.view.xml`): a launcher in the corner of the shell opens the
  chat page of `tl-chat` (`tl-chat/albert.view.xml`) over the page: the account's chats (new,
  rename, delete), the conversation, and a rail with what the agent presents (tables, charts, forms),
  its plan, its sources and what it remembers. E-Home's overlay of that page
  (`WEB-INF/views/tl-chat/albert.view.xml`) only adds the open page to the context of each turn. Every turn tells the agent the open page and what is
  selected on it (`<turn-context>`): each page writes its name and its selection into the window
  channels `pageView` and `pageSelection` of the shell (`<feed-channel>`), so "this device" and "this project"
  work.
- **The agent** is the engine's chat agent `TL_SingleAgent` ("Albert") with E-Home's application
  context (`WEB-INF/autoconf/ehome.ai.config.xml`): E-Home's terms (project, line, device,
  communication object, group address and its styles, datapoint type, building part, function, rule,
  controller, runtime image) and what E-Home does differently from ETS. The text is part of the
  system prompt of every run, in German and in English.
- **Rights** (`WEB-INF/autoconf/ehome.security.config.xml`, `AiToolAccessService`), see below.
- **The MCP endpoint** (`WEB-INF/autoconf/ehome.mcp.config.xml`), see below.

## E-Home's tools

Classes of `de.haumacher.ehome.ai` (`ehome.ai.config.xml`): on the chat's agent, published over MCP
as `ehome-building__...`, `ehome-devices__...`, `ehome-snapshots__...`, `ehome-wiring__...`, `ehome-templates__...`. Reading tools are in `data.read`
(installers and viewers), changing ones in `data.write` (installers; a dry run needs no approval).

| Tool | Changes | Runs |
|---|---|---|
| `buildingStructure` | - | the building tree of a project |
| `createBuildingParts` | yes, dry run | parts with their parts, in order (`BuildingDevices.insertVeto`) |
| `moveBuildingParts` | yes | `BuildingDevices.moveVeto` / `move` |
| `placeDevice` | yes | `BuildingDevices.place` |
| `searchCatalog` | - | `DevicePlanning.variants`, words in manufacturer, name, order number, catalog section |
| `listDevices` | - | lines with the next free number, devices with address, product, program, room |
| `planDevice` | yes, dry run | `DevicePlanning.addressVeto` / `nextFree` / `create` |
| `duplicateDevice` | yes, dry run | `DevicePlanning.duplicateVeto` / `duplicate` |
| `deviceParameters` | - | `DeviceConfiguration`: the page tree, a page's parameters with value, default, allowed values, edit veto |
| `setDeviceParameter` | yes | `DeviceSettings.setValue` (type, range, manufacturer's validations and calculations) |
| `deviceInfo` | - | `DeviceInfo`: the device at its address read over the project's path to the bus (gateway or controller), nothing written: identity beside the project's values, state, what was not read (haumacher/ehome #175) |
| `readOutDevice` | snapshot | `ReadOutJob` as the command "Read out" (tab Programming): the device read over the project's path to the bus, nothing written into it, the snapshot stored with the device, compared with the download image; the view's check (`Write` on the device, `compareVeto`) (haumacher/ehome #193) |
| `listSnapshots` | - | the snapshots of a device, newest first (`Snapshots.of`), with label, summary, completeness |
| `compareSnapshot` | - | `SnapshotFunctions.compare` (the panel's "Compare"): summary, every differing byte run (block, addresses, device's and plan's bytes), the messages per block, nothing truncated |
| `snapshotMemory` | - | the memory of a snapshot as read (16 bytes per line, `??` for a byte not readable; optionally `from`/`to` in hex), the descriptor, program identity and version, load states, table addresses, properties and notes (#228) |
| `takeOverSnapshot` | yes | `SnapshotTakeOver` (the panel's "Take over"): parameter values, connections and flags of the snapshot into the project, the device untouched; `Write` on the snapshot; then the comparison |
| `listGroupAddresses` | - | ranges, and per address (paged) name, identifier, description, type, range, functions, connections with device, room, object, function, channel, direction |
| `createGroupAddress` | yes, dry run | `GroupAddresses.veto` / `nextFree` / `create`, in the project's notation |
| `setGroupAddressType` | yes | `GroupAddressTypes.veto` / `setType` |
| `nameGroupAddresses` | yes, dry run | names, descriptions and identifiers (haumacher/ehome #130) of several addresses of one project in one call; identifiers checked together (`GroupAddressIds.problems`: syntax, uniqueness against the project after the change, application datapoints, reserved ids) |
| `deviceObjects` | - | communication objects with size, type, flags, default direction, connections |
| `connectObject` | yes, dry run | `DeviceSettings.connect`; refuses an object that does not fit the address (`GroupAddressConnections.problemsWith`) unless `despiteProblems` |
| `disconnectObject` | yes | `DeviceSettings.disconnect` |
| `programTemplates` | - | the programs of the catalog (words in manufacturer, name, version, ETS id) with products and whether they have a template (haumacher/ehome #174) |
| `objectKinds` | - | `ObjectKinds.kinds` in the program's base language (#166), paged: per kind its id (the identifier of its first placement, taken back for the kind), object, size, setting, channels, the inherited type or the mixed ones, the template's type; with a project the kinds its devices connect without a type (`untyped`, `untypedOnly`), computed from that project alone |
| `setObjectKindType` | yes | `ObjectKinds.setType` with a type of the kind's size (`typeChoices`), the template created where missing (`DeviceTemplates.create`) |
| `presets`, `preset` | - | the presets of a template; one with its values (parameter id, title, value) and objects with roles |
| `presetCandidates` | - | a device's channels; a channel's `Presets.candidates` (proposed marked), objects in effect, roles per purpose |
| `savePreset` | yes | `Presets.save` (values by parameter id, the proposed ones by default; objects by id with a role) |
| `deletePreset` | yes | deletes the preset as the page's command does |

- **Rights.** A changing tool checks `Write` on the project of its objects before it changes
  anything (E-Home's Java code is not access checked) and refuses without a user account. The
  template tools change master data and check what the page's commands check instead: who writes the
  device templates (`Presets.templateWriteVeto`, the E-Home administrators, #165), `Write` on the
  template or `Delete` on the preset; every account reads them. They declare no type of project
  data, and without a project they read none (#166). Objects
  come in as `Type:id` and are resolved with the read rights of the run.
- **Refusals** are the views' own reasons (their veto functions), in the user's language, as the
  shipped refusal object `{"refused": true, "reasons": [...]}`; nothing is changed then.
- **Answers** name what was created or changed by id and display text.
- **The open project:** every tab of a project passes the project in the page selection; the
  agent hands its id to the tools, which take any object of the project as well.
- **Transactions:** `readOutDevice` and `takeOverSnapshot` are `DATA_WRITE` tools like the other
  changing ones: the transactions of the views' code run nested in the turn's, and the turn commits or
  rolls back their changes with its others. The take-over records the revision of the outermost commit
  as the device's state (`Device#downloadRevision`) in an after-commit action (`ReadBack.takeOver`,
  TL #30531): the turn's revision as a tool, the command's own as the view's "Take over", nothing when
  the turn is rolled back. The read-out reads the bus inside the open transaction, which holds no
  database connection and no lock until the commit.
- **Not a tool:** programming a device, deploying, writing to the bus; creating group ranges (the
  view creates a range with its name only and its bounds in the form: there is no rule to run yet,
  the agent names the command).

Skills (`loadSkill`): `EHome_buildingLayout`, `EHome_devicePlanning`, `EHome_wiring`,
`EHome_deviceTemplates` (where a datapoint type belongs: the template for what the program means
in every installation, the project for what depends on it; the work list per project; presets),
`EHome_namingGroupAddresses` (room + function + kind, the project's language, status marked,
nothing invented, a table first, then one `nameGroupAddresses` call after the user agreed; the
identifiers derived from the names, `kueche.licht`, when the user asks for IDs too). The rules
skill (`EHome_rules`) names a group address by its identifier where it has one and suggests one
where a rule uses an address without; the logic tools accept a group address also by its address
where its datapoint has an identifier.

## Key and models

The provider is Anthropic. Its key is the named secret `tl_anthropic_api_key`; no key is in the
repository or the package.

- **Development:** an environment variable `export tl_anthropic_api_key=sk-ant-...` before
  `./mvnw -pl ehome exec:java`, or a file `~/.top-logic/secrets/tl_anthropic_api_key` (mode 600)
  holding the key.
- **Debian package:** as `root` (a technical administrator) on the engine's page
  *Administration › System › Secrets*: the key is written to `/var/lib/ehome/secrets/tl_anthropic_api_key`
  (mode 0600) and serves the next chat message, without a restart; removed there, the chat names the
  missing key again. Or `tl_anthropic_api_key=sk-ant-...` in `/etc/ehome/ehome.env`, then
  `dpkg-reconfigure ehome` (`doc/debian.md`, "Assistant and MCP endpoint"); a key there wins, and the
  page then cannot set it (haumacher/ehome #243).

Without a key the chat answers that the key is missing and names it; nothing is sent anywhere.

The models (`WEB-INF/conf/ehomeConf.xml`): `claude-sonnet-5-5` (the default), `claude-opus-5-5`
and `claude-haiku-5-5`, selectable in the chat. `tl_anthropic_models` (comma separated, the default
first) and `tl_ai_default_model` override them; a default model that no provider offers stops the
start of the agent runtime. The other providers the engine ships (`openai`, `mistral`, `xai`) stay
configured and are inactive without their keys: an installation that prefers another vendor sets
that vendor's key (`tl_openai_api_key`, ...) and `tl_ai_default_model`, and changes no file; a
default model outside that provider's default list also needs the list
(`tl_openai_models=gpt-5.5`, ...). The metadata of the models (context window, output limit, prices,
the thinking efforts) comes from the catalog bundled with the engine (since 8.0.0-alpha13.823 with
the Claude 5.5 models); the chat offers a thinking effort for each of the three, Haiku included.

## Who may do what

| Account | Chat | Tools |
|---|---|---|
| every account (the engine's group `user` every new account joins), the installers and the E-Home administrators (`ehome.administrators`) | the chat agent | read the model and the data (`model.read`, `data.read`); change data with the object tools (`data.write`: `updateObject`, `createObject`, `deleteObject`, `editText`) |
| technical administrator (`root`) | every agent | every tool (the checks are bypassed) |
| an account outside these groups | no launcher, no agent | none |

What a tool then reads and changes is decided per object by the account's role in each project
(haumacher/ehome #152, `ehome.security.config.xml`): it sees only the projects in which the account is
owner, editor or viewer (an E-Home administrator's reads every project and changes none it is no member of); an editor's or owner's tools change the project, a viewer's are refused
("Permission denied: your account may not change ..."); every account reads the shared catalogs.

- A tool reads and changes only what the account may read and change (`<security-config>`): the
  controllers' tokens and secrets and the projects' installation keys are never read by anybody but
  a technical administrator.
- **Every writing call asks the user** in the chat (approval card) before it runs.
- **A writing tool decides the right itself:** E-Home's tools check the right to change the project
  of their target before they write (`ToolSupport.writeDenied`, `LogicSupport.writeDenied`); since
  8.0.0-alpha13.823 the engine checks a turn's changes no second time at its commit (TL #30255).
- **The revision log names the change:** the commit of a turn carries the model's own account of it,
  or the messages of its writing calls, each naming the change and its target ("Building parts
  created in Haus: Erdgeschoss", "Object 0 Channel A of ... connected to Licht (1/1/0)"), in the
  reader's language (`de.haumacher.ehome.ai.I18NConstants`, TL #30276).
- **Not granted to anybody:** changing data with a TL-Script (`changeData`, group `script`): E-Home's
  TL-Script functions are not access checked and include writing to the bus; the privileged groups
  (`model.structure`, `agent.authoring`); the web (`egress`).
- **Never the assistant's:** deploying a runtime image, programming a device, writing to the bus.
  These stay the installer's commands in the views; no tool does them, and the application context
  tells the agent so.
- Planning devices, connecting objects and creating group addresses follow rules the views check;
  E-Home's own tools (below) run them, and the application context tells the agent to use them
  instead of the object tools.

## Trying it

1. Set the key (above) and start the app (`./mvnw -pl ehome exec:java` from the repository root).
2. Log in as an editor of a project or as `root`. The star in the lower right corner opens the
   assistant.
3. Open a project, select a device, and ask "Welche Kommunikationsobjekte hat dieses Gerät?" or
   "Which devices of this project are not placed in a room?". Ask it to rename the selected device:
   it shows an approval card first.
4. Log in as a viewer of the project: the same questions are answered, a change is refused by the
   role in the project ("Permission denied: your account may not change ..."). A project the account
   holds no role in does not exist for its assistant.

## Rules, simulation, functions, pages and blocks (#128)

The tools of `de.haumacher.ehome.ai.logic`, configured with their skills in
`WEB-INF/autoconf/ehome.ai.logic.config.xml`. The chat's agent loads a skill when a question needs it:

| Skill | For | Tools (group) |
|---|---|---|
| `EHome_rules` | writing, changing, explaining and trying rules, schedule entries and application datapoints; the rule language with worked patterns | `automation`, `explainRule`, `datapointUsage`, `checkAutomation`, `simulate`, `imageProblems` (`data.read`); `saveAutomation`, `deleteAutomation` (`data.write`) |
| `EHome_functionsAndPages` | functions from the proposal or by hand, control pages | `proposeFunctions`, `dismissFunctions`, `createFunction`, `createPage` (`data.write`) |
| `EHome_blocks` | virtual devices (room controller, sun shading, ...) | `blockTypes`, `blockStatus` (`data.read`); `createBlock`, `bindBlock` (`data.write`) |
| `EHome_externalValues` | the weather forecast and HTTP JSON services feeding application datapoints (#252) | `externalSources` (`data.read`); `saveExternalSource`, `deleteExternalSources` (`data.write`) |
| `EHome_diagnose` | "why did X not happen?" | `datapointUsage`, `explainRule`, `datapointRecordings`, `simulate`, `imageProblems`, `blockStatus` (`data.read`) |

- **Definitions.** Rules, schedule entries and application datapoints are written in the JSON of the
  runtime image with every expression, value and log message as text of the rule language. They are read
  by the import of an image (`RuleImport`) and checked field by field as the rule editor checks them; an
  item with the id of an existing one replaces it in place (what refers to it keeps referring to it).
  `saveAutomation` saves nothing when a field is refused; `checkAutomation` and every dry run try the
  change in a transaction that is rolled back.
- **The simulation** (`simulate`) runs the project's image - or definitions not saved yet - in E-Home's
  simulation of the controller, headless: the steps set values, let time pass (`wait`, `until`) and set
  parameters; the answer is the timeline of the rules' writes and logs. Devices are not simulated (an
  actuator does not answer), and nothing has a value before the scenario sets it.
- Viewers read, explain, check and simulate; saving, deleting and creating need `data.write`.
- No tool deploys, programs or writes to the bus; the skills name the installer's commands.

Try it against a running app (an installer's token in `~/.config/ehome/mcp-token`):

```bash
bin/ehome-mcp.py call ehome-rules__automation '{"project": "<project id>"}'
bin/ehome-mcp.py call ehome-rules__checkAutomation '{"project": "<project id>", "definitions": {"rules": [...]}}'
bin/ehome-mcp.py call ehome-simulation__simulate '{"project": "<project id>", "start": "2026-11-10T22:00", "steps": [{"set": "1/0/0", "value": "1.5"}, {"wait": "1min"}]}'
```

## Costs

Every message is a request to Anthropic, billed to the account of the key: the price per million
tokens of input and output of the chosen model (`ehome.ai.config.xml`; Sonnet 5.5 $2 / $10, Opus 5.5
$4 / $20, Haiku 5.5 $0.10 / $0.50). A turn sends the system prompt (agent, application context, the
tools: some ten thousand tokens, cached by the provider after the first turn of a conversation) and
the conversation so far; reading a large project costs more. The chat shows the cost of each run
after its duration; *Administration* → *KI-Modelle* lists the models with their prices. A budget per
account (`<budget>` of `AgentPolicyService`) is not set.

## External agents over MCP

The endpoint is `<host>/ehome/mcp` (in development `http://localhost:8080/ehome/mcp`; also with a
trailing slash). There is no anonymous access and no password; a client acts as an account of
E-Home in one of two ways (`WEB-INF/autoconf/ehome.mcp.config.xml`, in this order):

### Sign in with the E-Home account (OAuth)

E-Home is the OAuth authorization server of its own endpoint (TL #30274). A client is set up with
the address alone:

```bash
claude mcp add --transport http --scope user ehome https://<host>/ehome/mcp
# development: claude mcp add --transport http --scope user ehome http://localhost:8080/ehome/mcp
```

On its first connection (in Claude Code: `/mcp`, the server, *Authenticate*) the client is answered
`401` with `WWW-Authenticate: Bearer ..., resource_metadata="<host>/ehome/.well-known/oauth-protected-resource/mcp"`,
reads there that E-Home (`<host>/ehome`) is the authorization server, reads its metadata
(`/ehome/.well-known/oauth-authorization-server`, also `openid-configuration`), registers itself
(`/ehome/oauth/register`) and opens the browser on E-Home: the login page, then the consent page
(*Allow access*: the client, the host it returns to, the endpoint, the account, and the tool groups
the client may use, of those the account's roles grant (TL #30617); *Allow* or *Deny*).
From then on the client sends its access token (`tloat_...`, one hour) and renews it with its refresh
token (`tlort_...`, 30 days from the last renewal) by itself; nothing is copied by hand. Any account
signs in, an account in no group of E-Home too: the client can then do exactly what the account can.

- Every account sees its clients in *Settings* → *Connected applications* and revokes them there; an
  administrator sees every authorization under *Administration* → *Access control* → *OAuth
  authorizations*. An authorization nobody uses any more is removed after its tokens expired (the
  hourly clean-up of the engine); deleting an account deletes its authorizations.
- OAuth 2.1 requires TLS: the sign-in works over `https` (the Debian installation behind its proxy,
  `doc/debian.md`) and over `http` on the loopback interface only (development). Opened by the LAN
  address over `http`, the authorization endpoint refuses the request; there, use a personal access
  token.
- The address in the documents (issuer, resource) is `tl_host` or the address of the request; a
  client requires it to be exactly the address it was set up with.

### Personal access tokens (scripts)

For `bin/ehome-mcp.py` and other scripts, and for a client without the OAuth sign-in:

1. In E-Home: account menu → *Settings* → *Connected applications* → *New token*: a name (the
   client), the validity in days and, under *Agent interfaces (MCP/A2A)*, the tool groups the client
   may use (TL #30617; only those the account's roles grant are offered); a token without any is
   refused at `/ehome/mcp`, and the tools of the other groups are not offered to its client (the same
   tokens serve the agent access of `doc/agent-access.md` with their own permissions, TL #30367). The
   token (`tlpat_...`) is shown **once**. The tokens for the endpoint issued before TopLogic
   8.0.0-alpha13.836 were deleted by the engine's update, as were the authorizations of OAuth clients.
2. Keep it in a file of mode 600, never in a repository:
   ```bash
   install -d -m 700 ~/.config/ehome
   (umask 077; cat > ~/.config/ehome/mcp-token)   # paste the token, then Ctrl-D
   ```
3. A client with the token in a header:
   ```bash
   claude mcp add --transport http ehome http://localhost:8080/ehome/mcp \
       --header "Authorization: Bearer $(cat ~/.config/ehome/mcp-token)"
   ```
4. Revoke a token in the same settings tab; an administrator lists and revokes every token under
   *Administration* → *Access control* → *Access tokens*.

### How an agent finds the endpoint

An agent given only the address of E-Home reads `<host>/ehome/llms.txt` (what E-Home is, the
authorization server, the endpoint, both credentials, the `claude mcp add` commands and the
instructions of the server), the AI Catalog `<host>/ehome/.well-known/ai-catalog.json` and the server
card `<host>/ehome/mcp/server-card` (name, description, endpoint; read without a credential). The name
of the card is derived from the address (the host reversed and `ehome`), so every installation has
its own. A refused request answers in plain text with the same guidance.

What the endpoint publishes (`<exposed-tools>`): the tool groups `model.read`, `data.read` and
`data.write` - the groups of the chat, E-Home's own tools included. A call is decided for the token's
account exactly as in the chat: a viewer's client reads and is refused every writing tool. The tool
list (`tools/list`) names only the published tools the caller's groups grant; since every account
holds `data.write` and the role in each project decides per object, a viewer's client still lists the
writing tools, and is refused them in the projects it only views. The group `data.write` contains
`prepareUpload`, which gives a client a one-time address below `/ehome/mcp-upload/` to send a file to
(the proxy keeps these addresses out of its log, `doc/debian.md`).

An MCP call has nobody in E-Home to approve it: it is a background run, capped by the policy's
`<background-allowlist>`, which admits `model.read`, `data.read` and `data.write`. An installer's
client therefore changes data as the installer could in the chat; the approval is the client's own -
Claude Code asks before a tool the list marks destructive (every writing tool). Resources
(`toplogic://...`, the model and the objects) are read with the account's rights, without the
attributes nobody but an administrator reads.

Browsers are refused (`allowed-origins` is empty: a page of another site cannot reach a local
endpoint); command-line and desktop clients send no `Origin`. The host is not checked, as the Debian
package runs behind the installation's proxy.

### Without an MCP client: `bin/ehome-mcp.py`

The same endpoint from a shell, without changing a client configuration: the token from
`~/.config/ehome/mcp-token` (or the variable `EHOME_MCP_TOKEN`), the address from `--url` or
`EHOME_MCP_URL` (default `http://localhost:8080/ehome/mcp`).

```bash
bin/ehome-mcp.py tools
bin/ehome-mcp.py call model-query__query '{"expression": "all(`ehome.project:Project`)"}'
bin/ehome-mcp.py call ehome-building__buildingStructure '{"project": "EHProject:1234"}'
bin/ehome-mcp.py resources
bin/ehome-mcp.py read toplogic://model/modules/ehome.project/types
```

## Tests

`test.de.haumacher.ehome.ai` runs without a model and without a key: `TestAssistant` on the scripted
provider of `tl-ai-core` (`src/test/webapp/WEB-INF/conf/ehome-testAi.config.xml`, the engine article
`ai/testing-agents`) - an installer's turn reads the devices of a project, a viewer is refused a
writing tool, a run without a key names the missing secret; `TestMcpEndpoint` over HTTP with
personal access tokens - no token is 401, an installer initializes, lists and calls the query tool,
a resource read of a controller leaves out its token, a viewer is refused a writing tool, an
installer creates a building with a floor through `createBuildingParts` and a viewer is refused it.
`TestAssistantTools` runs E-Home's tools on the test system (a floor with rooms, a planned actuator
in the kitchen, a group address connected to channel A; the refusals of an address in use, a type or
object of another size, a building part of another project, a viewer; parameters, duplicate, move,
place; an installer who only views the project is refused each kind of writing tool by the tool's
own check; the commit messages of the writing calls), `TestToolCommitMessages` that every writing tool
names a commit message, `TestAssistantNaming` the naming of unnamed addresses (`src/test/fixtures/TestNaming.knxproj`).

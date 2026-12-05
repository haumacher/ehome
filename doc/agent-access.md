# Agent access

An agent outside the browser (Claude Code, a script) can work in a running E-Home session: read what
the session shows, open views, run commands. That way someone running E-Home in the cloud lets an
agent help configure or analyze a project without handing over a password. E-Home uses the engine
module `tl-layout-view-agent` (dependency in `ehome/pom.xml`; engine article `view-layer/agent-access`):
the endpoint `<host>/ehome/agent-api` and the access tokens of the application (`tl.accounts:AccessToken`,
the same tokens as for the MCP endpoint of `doc/ai.md`), issued by a user from their session.

## Giving an agent access

1. Log in to E-Home and keep the browser tab open: the agent drives this session, and what it does
   appears in the tab.
2. Account menu → *Einstellungen* / *Settings* → *Verbundene Anwendungen* / *Connected applications* → *Neues Token* /
   *New token*: a name, the validity in days, and the permission *Operate the user interface* (the
   agent acts) or *Observe the user interface* (it only reads).
3. The dialog that follows shows the **invitation** once, one line
   `<host>/ehome/agent-api tlpat_<secret>`. Hand it to the agent; it is not shown again (only its hash
   is stored).
4. When the agent is done: the same tab → revoke the token. A token also ends with its validity, and
   its access to the user interface with the session it was issued from (logout, timeout, restart of
   the server).

What the agent can do is exactly what the account can do in the browser: it sees the projects in
which the account holds a role (haumacher/ehome #152); in a project it views, the agent reads, in one it
edits or owns, it also edits, imports, programs and deploys (`ehome.security.config.xml`). A token that may only observe is refused every command. Each account
sees and revokes its own tokens (the engine's role `AccessTokenOwner`); an administrator lists and
revokes all tokens in Administration → *Access control* → *Access tokens*.

## For the agent: `bin/ehome-agent.py`

The invitation goes into a file of mode 600, by default `~/.config/ehome/agent-invitation` (or the
variable `EHOME_AGENT_INVITATION`); the script never prints the token.

```bash
bin/ehome-agent.py windows                              # the windows (browser tabs) of the session
bin/ehome-agent.py observe --actions                    # the controls of the window and their commands
bin/ehome-agent.py act /appShell/sidebar selectItem '{"itemId": "catalogs"}'
bin/ehome-agent.py navigate /ehome/view/projects
```

`observe` without `--actions` returns the tree of the window as the user sees it: invisible controls
are left out, a table lists the rows of its viewport (`id`, `label`, cell texts), and a node lists only
the commands it offers in its current state (a disabled button has no `click`). `--actions` returns
the flat list of the nodes that offer a command. `act` dispatches a command to the control at an
address taken from `observe`, and answers with `success`, the `error` of a refused command, and the
observation after it.

Since TopLogic 8.0.0-alpha13.823 (TL #30200) a row, tree node, option or card is named by the `id` the
observation shows for it, valid in this session: e.g. `act <table address> select '{"rowId": "v12"}'`
with the `id` of an observed row. The commands by business key (`selectByKey`, `activateByKey`) and
`dropObjects` are gone; a drop goes through the drop command of the target. An action with arguments
names its schema as `{"$ref": "#/schemas/<id>"}`, a reference into the member `schemas` of the
observation, which lists each schema once. The endpoint answers compact JSON (`bin/ehome-agent.py`
indents it).

A route URL reaches only the areas already displayed; an area of the sidebar is opened with
`selectItem` first. A refused or expired token ends with "the token is not admitted": the endpoint
answers it with 401; any other failure with its status and `{"error": ...}`.

## Operation

- Behind the reverse proxy of the Debian package (`/usr/share/doc/ehome/nginx-ehome.conf`) the
  endpoint is reached through the same `location /ehome/`; the invitation names the public address
  because the context's `RemoteIpValve` takes the scheme and host from the proxy's headers. An
  installation that is reached under another name sets `tl_host` (e.g. `https://ehome.example.org`) in
  `/etc/ehome/ehome.env`.
- Every request of an agent runs in the user's session; a command of the agent waits while a command
  of the browser runs, and the other way round.
- An admitted request records `lastUsed` on the token at most once a minute.
- Open points of the module, recorded in `doc/tl-todo.md` (TL #30048): any logged-in account may issue
  a token; an agent cannot open a session of its own.

Verified on the desk (2026-11-03): a token issued as `root` in the local app, `windows` and
`observe --actions` through `bin/ehome-agent.py`, `selectItem` on the sidebar switched the browser tab
to the controllers, a forged token was refused. Since 8.0.0-alpha13.833 (TL #30367) the tokens are
the application's access tokens; the agent tokens of before (`tlagt_`) were deleted by the engine's
migration and are issued anew.

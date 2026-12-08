# Invitations: new accounts by mail

An E-Home administrator invites a person by mail, and the person creates the account: name and
password are the person's own, the mail address is the user name. E-Home uses the engine's
self-service for it (modules `tl-security-selfservice-core` and `tl-layout-view-selfservice`, article
`authentication/self-service` of the developer docs), and adds the page to its own administration
and the rights of its administrators.

## What the administrator does

Sidebar, *E-Home administration › Invitations* (`app.view.xml`, the engine's view
`admin/access-control/invitations.view.xml`; a technical administrator finds the same page in the
engine's *Administration › Access control* as well):

- **Invite**: the mail address, the language of the mails and of the new account (preset: the
  administrator's), and whether the account must set up a second factor (empty: as every account).
  An address that has an account or an open invitation is refused at the field. The invitation is
  valid for 7 days.
- **Send again**: an open invitation is sent again with its link, an expired one with a new link and
  a new period.
- **Revoke invitation**: deletes an open or expired invitation; its link no longer works.
- **Revoke access** (for an accepted invitation): deletes the account created from it, and the
  invitation with it. Only a technical administrator may delete an account: an E-Home administrator
  sees the account of an accepted invitation (the rule `ehomeAdministratorSeesInvitedAccounts`) and
  is not offered the command.

The invited person opens the link of the mail (`/ehome/view/accept-invitation.view.xml?invitation=…`,
shown without a login), has a verification code sent to the address, enters it, gives the name and
a password and is logged in.

## What the new account may do

What every account may (`ehome.security.config.xml`): it is in the group `user`, reads the shared
master data and uses the assistant. It sees no project until an owner adds it as a member (tab
"Members" of the project, by its mail address), and creates none until an E-Home administrator makes
it an installer (*E-Home administration › Installers and administrators*).

## Rights

The role `ehome.Administrator` holds Read, Write, Create and Delete on the module
`tl.security.selfservice` (the invitations and the records of the self-registration, which the engine
secures below the security root). Nobody else reads an invitation. `TestAccessRights
#testAdministratorInvites` checks it, together with the rights of an account created from an
invitation.

## What the installation needs

Mail. Without it an invitation is created but not sent, and "Invite" says so. The settings are the
variables of the engine's `tl-mail-smtp`, for the Debian package lines of `/etc/ehome/ehome.env`
(`doc/debian.md`, "Mail"):

| Setting | Meaning |
|---|---|
| `smtp_active` | `true` switches the sending of mail on (default `false`). |
| `smtp_server`, `smtp_port` | The mail server; without a port, the default of the protocol. |
| `smtp_protocol`, `smtp_starttls` | `smtps` (default) or `smtp`; `smtp` with `smtp_starttls=true` for STARTTLS. |
| `smtp_user`, `smtp_pass` | The login at the mail server; `smtp_pass` is a secret (a line of `ehome.env`, or the page *Administration › System › Secrets*). |
| `mail_sender` | The sender address of the mails (default: `smtp_user`). |
| `tl_host` | The public address of the installation, which the link of a mail starts with. Without it the link starts with the address the inviting administrator has open. |

The texts of the mails (German and English) and the period of validity are options of the engine's
service `InvitationModule`.

## What comes with the module

- **Forgot password?** on the login page, while mail is set up: a code sent to the mail address of
  the account lets its owner set a new password (an account with a second factor confirms that
  too), and **Lost your authenticator app?** in the dialog of the second factor.
- The **self-registration** without invitation is off (`tl_self_registration`, default `off`); the
  tab "Registrations" of the engine's administration stays empty.

## Local check

A mail server that only stores what it gets is enough: start the app with `smtp_active=true
smtp_server=localhost smtp_protocol=smtp smtp_port=<port> mail_sender=ehome@example.org` in the
environment and read the mails where the server puts them.

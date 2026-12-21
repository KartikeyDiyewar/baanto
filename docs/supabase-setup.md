# Baanto Supabase setup

The splitting backend is the Supabase project `xkhwlmkabjqmlsmpejhp`
(`https://xkhwlmkabjqmlsmpejhp.supabase.co`). The Android app uses the project URL and the **publishable** key
from `gradle.properties`. Never put a `service_role` or secret key in the app or this repository.

## What is already applied

Migrations in `supabase/migrations/` were applied to the live project:

- `profiles`, `groups`, `members`, `expenses`, `expense_shares`, `settlements`, `changes`, `links`,
  `access_ended`, `devices`, `idempotency_keys`
- RLS enabled and forced on every public table
- `auth.users` insert trigger that creates a `profiles` row
- RPCs for groups, splits, family, invites, import, account deletion, and the public pay-link preview

To apply them again on a fresh project:

```bash
supabase db push --project-ref xkhwlmkabjqmlsmpejhp
```

or paste each file in order into the SQL editor.

## Auth settings Asad still needs to finish

1. **Email.** Enabled. Confirmation emails are on (`mailer_autoconfirm` is false), so Create account may ask the
   person to open the email before Sign in works. Turn on Confirm email only if you want that step.
2. **Google.** Currently off. Create a Google Cloud **Web** client and an **Android** client for `com.baanto.app`
   (and `com.baanto.app.debug`). Put the Web client id in `app.googleWebClientId`. In Supabase: Authentication →
   Providers → Google, paste the Web client id and secret, and add the Android client id. Enable Skip nonce check
   only if Credential Manager cannot pass a nonce.
3. **Redirect URL** for Google: `https://xkhwlmkabjqmlsmpejhp.supabase.co/auth/v1/callback`.

## App properties

```
app.supabaseUrl=https://xkhwlmkabjqmlsmpejhp.supabase.co
app.supabasePublishableKey=sb_publishable_…
app.googleWebClientId=          # empty until the Baanto Web client exists
app.linkHost=baanto.app         # host the static page in web/ here
```

Personal tracking works with no account. Sign-in is only for Groups, Family and Splitwise import.

## Friends' page

`web/` is a static Baanto page. Host it on `app.linkHost` and point it at
`POST /rest/v1/rpc/public_link` with the publishable key. Friends do not sign in.

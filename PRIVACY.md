# Baanto privacy policy

Last updated: 5 December 2026

Baanto is a free, open-source Android app that tracks your monthly spending from the bank and UPI SMS on your
phone, and lets you split shared expenses with friends and family. It is made and run by its maintainer
(<https://github.com/KartikeyDiyewar/baanto>). This policy says what the app and its server do with your information. The
code that does all of this is public in this repository, so every statement here can be checked.

**In short:** your SMS never leave your phone. Nothing about you is sent anywhere unless you sign in to split. Unless
you turn it off, the app asks GitHub once a day whether a new version exists; that request carries nothing about you
beyond what any web request does (your IP address). No ads and no analytics. Push messages for groups use Google's
Firebase Cloud Messaging, only after you sign in. Your data is never sold.

## 1. On your phone

- **SMS.** With your permission, Baanto reads the SMS on your phone and the new ones that arrive, to find payments
  and card bills. This happens on the phone only. SMS text and senders are never uploaded, never sent to us or to
  anyone else, and never written to logs. You choose during set-up how far back to read, and you can refuse the SMS
  permission and add payments by hand instead.
- **What the app keeps.** The payments it found, your categories and notes, accounts and cards named in the SMS,
  card bills, and your rules (for example "Swiggy is always Food"). It also keeps the text and sender of each SMS a
  payment came from, so you can see the original message, and of each SMS it could not read, so you can fix it in
  Needs review. All of this is stored in the app's private storage on the phone only.
- **Money you lent.** When you mark a payment as lent to a friend, or add a loan by hand, the app keeps the
  friend's name (one you type, or the name of a friend from your groups), the amount, the date, your note and what
  has been paid back. For a friend you pick from your groups it also keeps the account id or phone number the
  group knows them by, so they keep the same colour and are recognised in your groups; this stays after you sign
  out, while you have a loan to that friend. This list is stored on the phone only. It is never sent to the
  Baanto server, signed in or not, and your friend is not told and sees nothing. "Remind" writes a short message
  on the phone and hands it to the app you pick in Android's share sheet; it leaves the phone only if you send it,
  and we never receive it. Signing out keeps the list; a friend is forgotten when their last loan is deleted;
  uninstalling the app or "Delete account and data" deletes it all, and it is not backed up.
- **Your Google profile picture.** If you sign in with Google and your account has a profile picture, the phone keeps
  the picture's address (from the sign-in) and a copy of the picture, to show it in your own avatar on this phone.
  They are never stored or used by the Baanto server, and never shared with anyone else: the sign-in token Google
  gives, which the server checks, carries the address, but the server reads only your account id and name. Other
  people see the first letter of your name. Both are deleted when you sign out.
- **Export as CSV.** From Statistics you can save the expenses shown as a CSV file in your phone's Downloads, or hand
  it to an app you pick in Android's share sheet. The file is made on the phone and holds each expense's date, payee,
  category, amount, your share, account, whose it is and your note, never the text or sender of an SMS. It leaves the
  phone only if you share it; we never receive it.
- **Backups.** Android backup is switched off for Baanto, so this data is not copied to Google Drive or another
  phone. Uninstalling the app, or "Delete account and data", deletes it from the phone.
- **Notifications.** If you allow them, the app shows a notification when it finds a payment, when money that came
  in looks like a friend paying back a loan, when something changes in your groups, and when a new version of the app
  is ready. The notification text is written on the phone.
- **Update check.** Once a day, while "Check for updates" is on (You > App version), and when you tap "Check now",
  the app downloads one small public file, `latest.json`, from the newest Baanto release on GitHub to see whether a
  newer version exists. Nothing about you, your payments or your phone is sent with that request: no account, no
  installation id, no SMS. Only when you tap "Download and install" does the app read `latest.json` and `SHA256SUMS`
  from the release again and download the new version; it is checked against `SHA256SUMS` and then installed by
  Android after it asks you. The switch starts off when another app store (such as Obtainium or Orion)
  installed Baanto, and you can turn it off at any time. Debug builds never ask GitHub.

## 2. When you sign in (optional)

Sign-in is needed only to split with friends, to share a Family month and to import a group from Splitwise. If you
never sign in, nothing about you is stored on the server.

You sign in with email and password, or with Google through Android's Credential Manager. Supabase Auth keeps the
account, and Baanto stores:

- your **email address** (for email sign-in) and your **name**. A Google profile picture stays on your phone
  (see section 1);
- the **phone number** and **UPI ID** you choose to add, if any. Your phone number is shown only to people in your
  groups and is never shown on the friends' web page. Your UPI ID is shown to people in your groups and, on the
  friends' web page, to someone who owes you, so they can pay you. It is not checked by us;
- **sessions**: hashed sign-in tokens, so you stay signed in;
- a **push token** for each of your phones (at most three), so the server can tell the phone that a group changed.
  It is stored with an **installation id**, a random id the app makes once when it is installed, so the server knows
  which phone a token belongs to.

## 3. What you share, and with whom

The server stores only what you put in a shared place:

- **Groups and splits:** the group's name, its members, and each expense you split: description, category, amount,
  date, who paid and each person's share; and settlements (who paid whom, how much, and how: UPI, cash, bank transfer or other).
  Everyone in the group sees these. Your own payments that you do not split, and the money you lent, never leave the
  phone, and neither do the account, card, note, exact time or SMS behind a split.
- **Friends without the app:** when you add a friend who does not use Baanto, the name and phone number you type
  are stored and shown to the group. Their phone number is never shown on the web page.
- **Links for friends:** "Remind on WhatsApp" and invites make a link (`https://<link host>/pay/...`). Anyone who has
  the link can open a page with your name, what that friend owes and the expenses behind it, and your UPI ID for Pay
  by UPI. Links expire after 90 days (Family invite links after 7 days) and can be revoked. You send the message from
  your own WhatsApp; Baanto does not send it.
- **Family month:** only the payments you mark as Family are shared with your family: description, category, amount,
  date and who paid. Never the note, account, card, SMS or exact time.
- **Import from Splitwise:** the export file you pick is read once on the phone and never saved, logged or uploaded.
  Only the group it holds (names, expenses, amounts, dates and shares) is sent, as for any group you make. Friends'
  phone numbers are not imported.

## 4. Who processes the data

- **Cloudflare** hosts the server (Cloudflare Workers, the D1 database and Durable Objects) and the friends' web page
  (Cloudflare Pages). Their privacy policy: <https://www.cloudflare.com/privacypolicy/>.
- **Google** provides sign-in (Google Identity Services, through Android's Credential Manager) and push messages
  (Firebase Cloud Messaging). Push messages carry only ids (a group id with a version number, or a group id and a member
  id for a reminder), never names, amounts or text; the phone then fetches the change from our server and writes any
  notification itself, so no expense passes through Google. The app sets up the Firebase library itself at start-up,
  with Firebase's automatic start-up and automatic push token switched off, and asks for a push token only while you are
  signed in. The phone then registers a Firebase installation id (Firebase's own, not the app's installation id above)
  with Google and gets the push token through Google Play services. Signing out deletes the token. Firebase Analytics is
  not included in the app. To show your profile picture, the phone downloads it from Google's servers once after you
  sign in with Google; Google sees that request, as it sees any request from your phone, and nothing of your Baanto
  session is sent with it. Google's privacy policy: <https://policies.google.com/privacy>.

- **GitHub** hosts the app's releases. The daily update check (section 1) and a download you ask for are requests to
  GitHub's servers, which see your IP address as they see any request from your phone; nothing else about you is sent
  with them. GitHub's privacy statement:
  <https://docs.github.com/en/site-policy/privacy-policies/github-general-privacy-statement>.

Nobody else receives your data. We do not sell or rent it, and we do not use it for advertising.

## 5. Logs

The server logs one line per request: the method, the route pattern (for example `/v1/groups/:gid/expenses`, never
the real ids), the status, an error code and how long it took. It never logs names, phone numbers, UPI IDs, amounts,
descriptions, tokens, request or response bodies, or IP addresses. Cloudflare keeps these lines for a few days.

## 6. How long data is kept

- Your account, and the groups you are in, are kept until you delete them.
- Expired or signed-out sessions are deleted 30 days later; expired or revoked links 30 days after they end.
- A deleted group is removed from the database by a daily job, a little at a time.

## 7. Deleting your data

- **On the phone:** uninstall the app, or use "Delete account and data".
- **On the server:** You > Account > "Delete account and data" deletes your account, your name, phone number, UPI ID,
  sessions and push tokens. Groups that only you use are deleted. In groups shared with others, your expenses stay so
  everyone's balances stay right, and your name becomes "Former member". Your Family payments leave the family.
- **Removing someone else's details:** anyone in a group can edit or remove a friend who does not use the app.
  If you were added to a group without using Baanto and want your name or number removed, ask anyone in that group,
  or contact us (below).

## 8. Security

Connections to the server use HTTPS. Sign-in tokens are stored hashed on the server and encrypted on the phone with
a key from the Android Keystore. Share links are random, stored hashed and expire. Security problems can be reported
privately: see [SECURITY.md](SECURITY.md).

## 9. Children

Baanto is not directed at children.

## 10. Changes

When this policy changes, the new version is published here with a new date. The history of every change is in this
repository.

## 11. Contact

Email **akhilu.design@gmail.com** for any privacy question or request, such as removing your details. You do not
need a GitHub account or the app. You can also open an issue at <https://github.com/KartikeyDiyewar/baanto/issues>;
please do not post SMS text, account numbers or other personal details in a public issue. Security problems can be
reported privately as described in [SECURITY.md](SECURITY.md).

# Product notes

Name: **SumBuddy** (sum + buddy), chosen by the owner on 2026-11-20 in place of the working name "Xpense". The name
the app shows lives in one place, the `app_name` string resource; the friends' page build reads it from there too.

The internal names stay as they are, because renaming any of them breaks installed apps: the application id
`com.akhilux.xpense`, the Kotlin package `com.expenses.app`, the Worker `xpense-api`, the D1 database `xpense` and
the Google Cloud project `xpense-515014`.

The link host is `sumbuddy.pages.dev` (`app.linkHost`), since 2026-11-27, when the owner asked for the sharing link
to carry the app's name. Until then it was `xpense-pay.pages.dev` (`app.oldLinkHost.sumbuddy.pages.dev`), and versions up to 0.3.2 still
make their links on it. Those links keep working: the old Pages project sends a browser on to the new host and still
serves `assetlinks.json`, and the app opens a link on either host. The old project must never be deleted: its name
would be free for anyone, and every old link would then open their page (`docs/server-setup.md` 3.4).

## What the app is

An Android-first app for people in India that:

1. **Tracks monthly expenses automatically** by reading bank and UPI SMS on the phone. This is the main feature.
2. **Splits shared payments** with friends and groups. This is the second feature.

Nothing from the SMS inbox leaves the phone. Only expense entries the user chooses to share go to the server.

## Decisions that the design does not show

- A detected payment asks the user to **Add**, **Split**, **Ignore** or mark it as **Lent to a friend** (0.4.0). It is
  never added silently.
- When more than one payment is waiting, Home's payment card shows **Review all N**. With exactly one waiting, Home
  is unchanged. Notifications are unchanged.
- **Ignore on Home** (0.3.3) puts "Payment ignored" with the payment ("₹450 at Swiggy") and **Undo** in the card's
  place; with more waiting, the next one takes the card under it. Undo puts the payment back on Home, still waiting.
  The bar goes after about 6 seconds (longer with Android's "Time to take action", no time limit with TalkBack on),
  when Home is left, or when the next one is ignored: it then names that one, and Undo brings back only the last one
  ignored, as on Review payments.
- **Review payments** shows the waiting payments one card at a time. Only debits waiting for a decision are in it;
  money in never is. Swipe right adds to spending, swipe left ignores.
- The Add and Ignore buttons under the card do the same as a swipe, so swiping is never the only way. TalkBack
  offers Add and Ignore as actions on the card.
- While dragging, the card tilts and shows a stamp: "Add" with a check icon, or "Ignore" with a ban icon.
- The card's category chip opens Choose category. "Split it instead" on the card opens Split it (splitting needs
  sign-in; see Server below for where Sign in appears).
- **Edit details** on the card (0.3.3) opens a sheet over the stack with what Add to expenses lets the person change:
  Paid to, Category (chips and More), Count it in (Just me or Family), Note and "Do this every time". Amount, date and
  account stay read-only (editing what the bank SMS says would break duplicate detection and card bill matching).
  Save only updates the card: the payment still waits, and is added or ignored by a swipe or the buttons. Undo never
  takes an edit back. The card shows a "Count it in · Family" row when the payment counts for Family (a "Do this every
  time" rule can make it wait so) and a "Note" row when it has one, so nothing is shared without being seen.
- Progress reads "3 of 14". Undo brings back the last decision.
- Remove animations (animator duration scale 0) turns all motion off app-wide: the review card is not flung or
  tilted, and the next card simply replaces the last. Haptics follow the system Touch feedback setting.
- **Add all** (top bar) asks first in a sheet: count, total, a breakdown by suggested category, and that each
  payment gets the category shown and can be changed later in Activity.
- When none are left, **All sorted** shows how many were added (with the total) and ignored, with Done back to Home.
  Undo there reverses the last action; after Add all it puts every one of them back to waiting.
- **Search in Activity** (0.3.3) starts from the round search button beside + Add. The Search field takes the place
  of the two tiles; the chips stay and narrow the results. A payment is found by its payee, its note, its category
  or its amount, never by its SMS text. A number finds the whole payment, the person's share or a split's whole bill
  in whole rupees ("₹", "Rs", commas and paise ignored); with several words, every word must be found. The line under
  the chips counts the matches and adds what they count for the person, as the month counts it (money in, card bill
  payments and ignored ones add nothing; with nothing counted the total is left out). Back closes search. Search
  reads Room with the typed words (payee, note, category, amount, account, split bill, lent friend), then
  `ActivitySearchQuery` refines those matches.
- **Activity filters and history.** Activity lists the whole stored history in pages of 50, with Load more. Date
  chips are All time, This month, Last month, Last 3 months and Custom. Filters cover category, account or
  instrument, money out or in, amount and sort. The tiles count the chosen range and filters. Waiting imported
  payments offer Review; SMS tracking offers Scan older SMS.
- **Change the others too** (0.3.3). After the person changes the category of a payment on Expense detail (on Choose
  category, or with Save changes), older payments of their own to the same payee that are in another category are
  offered the new one: "5 older payments to Apollo Pharmacy are still in Other." with "Move all 5 to Medical" or
  "Only this one" (the words follow the count). Only their own added debits count, matched by the payee the app shows;
  a split a friend paid, waiting and ignored payments, money in and newer payments are left out, and for Card bill a
  split stays where it is. Moving shows "5 payments moved · Now in Medical" with Undo, which puts each one back in its
  own old category; the bar goes after about 6 seconds (as Undo after Ignore), on Edit and when the screen is left.
  Nothing is asked when nothing else would move. "Do this every time" still covers only future payments.
- Only the user's **own share** of a split counts in their month.
- **Family** is a pooled group with no owing. A Family expense counts in the payer's month and in the family month.
- The user chooses how far back to read SMS during onboarding: start fresh, this month, last 3 months, or from a date.
- UPI Lite top-ups and loading the user's own wallet are not spending; each payment made from UPI Lite or the wallet is.
- Credit card payment-due reminders are used only for the card's due date and amount, never as spending.
- Only the bank's SMS counts for a payment. Biller and merchant receipts are skipped, and when two messages report
  exactly the same amount close together, the bank's one is kept.
- Reward and loyalty points, coins, miles and store vouchers are not money, even when the SMS prints them in rupees
  ("Rs.200 loyalty points have been credited") (2026-11-18, owner). A real payment lost is worse than points shown as
  money in, which is never counted as spending, so the rule is closed (2026-11-20, lead, after five wider rules each
  lost real money in testing). A message is skipped as points only when all three hold:
  - it is money in (every debit reads as before; a store's points or voucher spend is a waiting debit the user can
    ignore);
  - no bank sent it;
  - its amount is labelled as points right after it: the amount, up to two label words (loyalty, reward, bonus,
    welcome, cashback, club, member, or one brand name such as PAYBACK or Flipkart), a unit (points, coins, miles,
    SuperCoins, NeuCoins and the like, a gift card, a voucher, store credit or a credit note), then "credited",
    "added", "awarded", "earned" or "issued"; or the amount, "credited as" or "credited in", the same labels and a
    unit that ends the phrase ("Rs 100 credited as NeuCoins"; "Rs 2,000 credited as gift card refund to your bank"
    stays money in).
  A message that prints no money amount and only moves points ("500 SuperCoins credited") is skipped instead of going
  to Needs review, from any sender; one that prints money without Rs ("Salary 52,000.00 and 100 bonus points
  credited") still goes to Needs review. Everything else reads as before. Accepted limits: store credits, store wallets
  and points "worth" rupees whose amount is not labelled that way ("Rs 150 credited to your Croma loyalty wallet",
  "400 PAYBACK points worth Rs 100 credited"), and a bank's points message that prints a rupee amount, still show as
  money in. Money in rows already stored are removed once after the update only when no bank sent the SMS, the parser
  now skips it as points, and the user had not touched the row (amount, direction, payee, category, note, split,
  group); debits and Needs review items are never removed.
- Friends do not need the app. They get a web link.
- Splitwise import is a file upload of one group's export, reached from New group and from You. There is no account linking.
- Text and number entry use the system keyboard. The app draws no keypad.
- Minimum text size is 14sp and touch targets are at least 48dp. State is never shown by colour alone.

## Version 1 scope

- Everything in the design is free.
- **Plus is not in version 1.** The Plus paywall, Plus unlocked, the "SumBuddy Plus" row on the You screen and the
  "Plus (paid)" flow branch are drawn in the design but must not be built or shown yet.
- Bank linking through Account Aggregator is later, not version 1.
- Splitwise import is built on the phone (2026-11-20): "Import from Splitwise instead" on New group opened from the
  Groups tab, and You > More. It needs sign-in. Its server route is live since 2026-11-20. Groups (empty) does not offer it, in the app or the design (2026-11-18).

## Server (decided 2026-11-17)

- The app must run at zero cost. The server is only for splitting: sign-in, groups, shared expenses, sync, push
  and the friends' web link. Personal tracking never needs it.
- Cloudflare: Workers (API), D1 (database), Durable Objects (live sync per group), Pages (the web link on a free
  `*.pages.dev` address). Push goes through FCM, using a free Firebase project for messaging only.
- Sign-in is "Continue with Google". There is no phone OTP, because SMS codes always cost money. The design's
  Sign up (phone) and Enter code screens are gone; the phone number is optional and is not verified.
- Onboarding has no sign-in: personal tracking needs no server, so a person can use the app without an account.
  Sign in is asked only when it is first needed: opening Groups (Groups shows "Split with friends" with the
  Google button), tapping Split on a payment (Sign in opens first; Not now leaves the payment waiting), or "Sign in
  with Google" on You. "I already have an account" on Welcome opens the same Sign in screen.
- Sign in shows the reason ("Sign in to split with friends. Your SMS stay on this phone."), the "Continue with
  Google" button drawn to Google's branding guidelines, and Not now. Android's account sheet (Credential Manager)
  may appear by itself; the button stays for phones with no Google account on them.
- After the first sign-in, "Your name (after sign-in)" asks for the name (filled from the Google account) and an
  optional phone number, labelled as not checked and only used to help friends find the person. Saving it also
  sets the name used on Home. The phone number is never sent before sign-in.
- Options and sources: `docs/backend-options.md`.
- Accounts (set up 2026-11-17, all free): Cloudflare (D1 `xpense`, Worker `xpense-api` on
  `akhilu-design.workers.dev`, Pages `sumbuddy.pages.dev`, and the old link host `xpense-pay.pages.dev`), Google Cloud project `xpense-515014` (sign-in clients,
  no billing), Firebase on the same project (Spark plan, push only). The app id is `com.akhilux.xpense`, because
  `com.expenses.app` is taken on Google Play. Steps and where each value lives: `docs/server-setup.md`.

## Splitting decisions (2026-11-17)

- **UPI ID.** "Your name (after sign-in)" and You > Account have an optional "UPI ID" field (for example
  name@okaxis). Its note says friends in your groups see it on pay links. It is what "Pay by UPI" pays to; a person
  with no UPI ID gets "Ask {name} how to pay" on the friends' page instead of a Pay button.
- **Forwarded links.** Opening a friend's link in the app joins the group in that friend's place at once. For 7 days
  the group owner sees "{name} joined · Not {name}? Undo" on the group; Undo removes the person who joined, puts the
  friend's place back as a friend without the app, and turns that link off. The owner is the person who made the
  group and is shown on the group's Members list.
- **A friend's link.** Any member can send a friend a link, and Turn off link stops every link of that friend, whoever
  sent it. A phone knows only the links it made, so "link sent" and "Link is on" (46) appear only for those. For a
  friend with none, the same sheet says "No link from this phone" (never that the link is off), offers Remind, and
  still offers Turn off link for a link sent from another phone.
- **Delete account.** Groups where the person is the only app user are deleted. In groups shared with other app
  users the person's name becomes "Former member", so everyone else's balances stay right. The Delete account
  screen says this in place of "your groups".
- **Category on a split expense.** Add expense keeps its CATEGORY chips when "Split this" is on, so a split expense
  still gets a category for the month view. Design 15 does not draw them; the owner chose to keep them (2026-11-18).
- **Avatar colours.** The person is always Purple. Other people take Green, Pink, Blue, Orange, Yellow, then Green
  again, in the order they first appear (groups oldest first, members in stored order). Named groups take Green,
  Yellow, Blue, Pink, Orange, then Green again, oldest first. A split with one friend takes that friend's colour.
- **Chip outline.** A chip that is not selected keeps the design's light `color/border/subtle` outline. A darker
  `color/text/tertiary` outline was tried and the owner preferred the design. The selected chip is solid with no
  outline, so the states still differ by shape as well as colour.
- **Buttons on grey cards.** A Secondary button on a grey (`color/bg/surface-raised`) card or sheet, such as Split on
  Home's payment card, Not now on the tip or Turn off link, uses `color/bg/on-raised`: lighter than the card in both
  themes. A button the colour of its card reads as disabled (owner, 2026-11-18).

## Family (decided 2026-11-18)

Spec: `docs/family.md` (rules, server, phone, screens, decisions). Design: `design/spec/screens/06-family/00` to `28`,
`02-everyday/51`, `04-you/00` and `06`; flow lane "03B Family month". Built 2026-11-20 (server, data layer, screens).

- **What it is.** A family is a pooled month for two people with no owing: a server group of kind `family`, free (no
  Plus). A Family expense counts in full in the payer's own month and in the family month; nets are always 0, so
  settle up, reminders and balances never apply.
- **Who.** 2 people in version 1 (the invite counts as the second), one family per person, both enforced by the
  server. The owner (who set it up) removes the partner; anyone cancels an invite or leaves. There is no Delete
  family: the server ends a family when its last member on the app leaves.
- **What is shared.** Only the payer's own payments marked Family, added, in rupees and not split: payee (with the
  UPI-ID rule of splits), category, amount, India date and who paid. Never the note, account, card, "paid with", SMS
  text or sender, exact time, or a Just me expense. Only the payer edits or deletes a family expense; the partner's
  rows on Home and Month view (Family) are not tappable. A payment cannot be both split and Family.
- **Earlier Family expenses.** Those already tagged Family on the phone are shared when it sets up or joins a family;
  Set up Family and Join Family say how many first ("Your 12 Family expenses on this phone are shared too."), which is
  the consent. After leaving, being removed or deleting the account, that person's expenses leave the family month
  and keep their Family tag on their phone.
- **Invite.** Set up Family's "Invite partner" makes a link (`https://<LINK_HOST>/pay/<token>`, the friends' link
  mechanism) and opens the system share sheet, not WhatsApp only. Family links live 7 days. No lookup by phone
  number. The partner needs the app; the web page says who invited them and to get the app.
- **Where it shows.** Home's Me / Family toggle (the side is app-scoped and resets to Me in a new process): without a
  family, this phone's Family rows and a Set up Family card; with one, the family month (By person, Top categories,
  Latest) and the Balance Card opens Month view (Family). The You tab has a FAMILY row. Activity's Family filter is
  unchanged (this phone's own rows).
- **Online only.** Set up, join, invite, cancel invite, remove and leave need the network (Offline or Problem banner);
  renaming and Family expenses are queued and work offline.
- **Notifications.** Only "{name} joined {family}" (it opens Home on the Family side). Family expenses sync in the
  background with no notification.
- **"Do this every time"** remembers Family too ("Swiggy is always Food · Family"): the next payment to that merchant
  waits with Family chosen; it is still never added without a tap.
- **Sign in.** Set up Family and Family settings ask to sign in first with the family copy ("Share a family month"); a
  family invite link opened signed out uses the Join group copy, since its kind is known only after sign-in.

## Card bills (decided 2026-11-21)

Spec: `docs/card-bills.md`. Design: `03-getting-paid-back/04` and `20` to `26`, `02-everyday/145` and `146`; for
0.3.3 also `03-getting-paid-back/27` to `32` and `02-everyday/153`, `160`, `163` to `167`, `189` and `190`.

- **Reminders go to the person only.** The automatic reminder is a notification on the phone at 09:00 three days
  before a card bill is due (never between 21:00 and 09:00). Friends get something only when the person taps Remind
  everyone, or the notification's Remind friends (D1).
- **What friends owe of a bill** is, per friend and group, the smaller of their shares of the bill's split card
  payments and what they owe the person in that group now, because repayments are not tied to expenses (D9).
- **Paid** is read from the card's own "payment received" SMS after the statement: a bill is paid once they add up
  to it. A minimum-due payment does not mark it paid (D13).
- **Paid, 0.3.3** (decided 2026-11-27): two more ways. A payment in the category Card bill (guessed from the bank's
  "towards credit card payment of card XX2217", CRED, or chosen) closes the bill it pays: the card digits the SMS
  prints, else the only bill still open whose dates hold the payment, else the one whose total is exactly the
  payment; otherwise, or when a bill already marked paid has exactly that total, it pays none and says "Not matched
  to a card bill". Waiting, added and ignored payments all
  count; part payments add up, and the card's own credit and the bank's debit are never added together (D27). Home
  then says "Bill marked as paid" with Undo for three days (D29, D30). And the Card bill view has "Mark as paid",
  asked first, with "Not paid yet" on the paid bill (D28). There is no "Which bill did this pay?" picker.
- **Manual mode** shows no card bills on Home and sends no reminders (D16).
- **Where it shows:** a CARD BILLS card on Home (Me side), one row per card's latest bill, until it is paid. The
  design draws no in-app entry; Home is the only one (D17).
- Card bills, the reminder and its text stay on the phone; the server gets nothing new.

## Categories (decided 2026-11-27, 0.3.3)

Design: `design/spec/screens` (`02-everyday/06`, `183` to `185`, `189`, `202`; `04-you/33` to `46`), lane 02B of
`design/spec/flow.md`.

- **Two more built-in categories, short names:** "Medical" (`MEDICAL`, new icon `medical`, "Pharmacy, doctor, tests")
  and "Card bill" (`CARD_BILL`, the `card` icon, "Credit card payments, CRED"), just before Other: …, Fun, Medical,
  Card bill, Other. The quick chips stay Food, Groceries and Travel. The names are stored and sent: never rename them.
- **Guessed** from the payee: pharmacies, hospitals, clinics, 1mg and the like are Medical; CRED and "credit card"
  payees are Card bill. Splitwise's "Medical expenses" imports as Medical.
- **A card bill payment is not spending.** What the card bought is already counted from the card's own payments, so
  an expense in Card bill is listed with "Not counted" (Expense detail: "Not counted: pays a card bill") and left out
  of the month's total, the category totals (Month view lists it under "Not counted in spending"), Family and
  splitting: it is never shared in the family month nor in Home's Family total, Split is not offered for it (Home's
  payment card and the "Payment detected" notification offer Add and Ignore only; Split it opened another way says
  why), and a group expense typed or guessed as Card bill is Other. Review's All sorted leaves it out of the amount
  added and says "Not counted: 1 pays a card bill." The state is said in words, never by colour alone.
- **Other people:** groups, Family and the friends' page know both names; a phone or page that does not yet shows
  Other. A server not yet deployed with them gets Other from the app (docs/server.md, "Build notes, categories").
- **Categories of your own** (`22` to `31`): a name (unique, without case or spaces: not a built-in name nor another
  own one; at most 24 characters; never blank) and one of 29 3D icons (the last four, pet, gift, fuel and school,
  `94` and `95`, belong to no built-in category); no colour and no "counts as". Made from the
  "New category" row that ends Choose category (the new one is then picked for the payment) or from You > Categories,
  where each one opens Edit category (the whole row; "Edit" says so). Built-in categories cannot be renamed, hidden
  or moved. Deleting one asks first ("12 expenses move to Other") and moves its expenses to Other; "Do this every
  time" rules that gave it end. They are ranked with the built-in ones on Month view and named on every row, Choose
  category, the chips and Review payments. They live in the table `custom_categories` and never leave the phone:
  an expense in one stores the fallback Other, which is all that groups, Family, the friends' page and the server see
  (and what an older app shows). A split or family expense of the person's own keeps its own category on their row
  while the shared one says Other, and takes the shared one when someone changes it. Family month shows Other for
  everyone, so both partners see the same totals. Splitwise import never makes one.

## Theme switch (decided 2026-11-27, 0.3.3; Theme sheet 2026-11-28)

Design: `design/spec/screens/04-you` (`00`, `06`, `17` to `21`, `31`; component Theme Button), lane 09B of
`design/spec/flow.md`.

- **One round button at the end of the You profile row**, on every You screen, signed in or not. Its icon shows the
  theme on screen: the sun while Dark is on, the moon while Light is on. A tap opens the **Theme sheet** (owner, round
  two, 28 Nov): Light, Dark and Match the phone, each with its 3D icon (sun, moon, phone) and a tick on the chosen one.
  A tap on a choice applies it at once and closes the sheet; the activity is not restarted, and the status and
  navigation bar icons follow the app's theme, not the phone's. Screen readers hear the button as "Theme" with the
  choice ("Theme, Match the phone") and each line of the sheet as selected or not. The button plays no haptic (it
  opens a sheet); choosing another line plays the selection tick.
- **Match the phone is the default** (setting `theme`: `SYSTEM`, `LIGHT` or `DARK`), after the update from 0.3.2 and
  on a new install, so nobody's look changes. Light or Dark is kept until another choice; a change on the phone then no
  longer changes the app. You has no THEME section and no switch row: suggestion 7's "Match the phone" switch was
  replaced by the sheet before release.
- **The first frame is already right.** A copy of the choice is kept for the start (`ThemeMirror`), and on Android 12
  and later the app's own night mode is set too, so Android's launch screen is drawn in the chosen theme. Before
  Android 12 the launch screen follows the phone. Notifications are drawn by the phone in its own theme.
- The choice stays on the phone; nothing is sent.

## Statistics (decided 2026-11-27, 0.3.3)

Design: `design/spec/screens/02-everyday` (`211` to `242`, `243`; components Scope Picker, Segmented Toggle (three),
Share Row, Bar Chart), lane 02C of `design/spec/flow.md`.

- **Free, for everyone, on the phone only.** Every figure comes from data already on the phone; nothing new is sent
  and the server and the friends' page show no statistics. Plus is not involved.
- **One screen.** Who: the Scope Picker in the top bar ("Me", "Family", or a group's or friend's name) opens "Show
  statistics for" (Me, Family when there is one, each group, each friend); it is left out when Me is the only choice.
  When: one row of chips, This month, Last month, Last 3 months, This year and Custom ("Choose dates", From and To with
  the phone's date picker). Then Category | People | Time, the Spent and A day tiles, and the view. It opens on the
  scope and month it came from (Month view's "Statistics", Month view (Family)'s, a Group page's Statistics row: This
  month for the current month, Last month, or an older month's own days as Custom); the dates are not remembered.
- **The Statistics button** (owner, 28 Nov, round two; `00` to `03`, component Top Bar Action (icon)). On Your month
  and Family month it sits at the right of the top bar: the line chart icon and the word "Statistics", both green
  (`color/text/brand`), one button with one touch area (117 x 48) that screen readers call "Statistics" (the icon says
  nothing). A month with nothing in it has none (`04`, `05`).
- **Counting.** Me is the month rule (the person's share of added rupee debits, Family in full, group shares
  included), so This month says what Home and Month view say. Family counts full amounts for whoever paid. A group
  counts full amounts with each member's stored share and "Paid ₹X"; money paid back (settlements) is never counted.
  Card bill payments are not spending anywhere. The person's own categories are their own rows for Me and Other for
  Family and groups. In Me, People is By group (Just you, Family, each group) and By account ("No account" for cash,
  by hand and what friends paid).
- **Figures.** Bars by day up to 31 days, by Monday-to-Sunday week up to about 4 months, by month beyond; This month and
  This year cover the whole month or year (days still to come are empty bars), Last 3 months ends today. "A day"
  divides by the days from the later of the range's start and the tracking start (Me only) to the earlier of its end and
  today. Percentages use largest remainder, so they add up to 100. Every bar has its amount in words for screen
  readers, and the chosen one is labelled.
- **Export as CSV** (suggestion 8, `87` to `90`). "Export as CSV" ends every view (not when the dates hold nothing) and
  opens a sheet with the dates, whose and the row count; Share hands the file to Android's share sheet, Save to
  Downloads saves it with no permission (Android 8 and 9: Android's "Save to" screen). One row per counted expense,
  oldest first: Date, Payee, Category, Amount, Your share, Account, Whose, Note; the person's own categories by their
  own name for Me only. Never the SMS text or sender. The file is made on the phone and leaves it only when the person
  shares it.
- **Month ring on Home** (suggestion 9, `91` to `93`). With something spent, a 64 ring at the top right of Home's
  spent card shows the month by category, counted as Statistics counts This month (Me, or Family on the Family side
  with a family), in one colour with gaps and no numbers: at most five slices, the four largest and then the rest. It
  is one button, "Statistics for your month" or "Statistics for the family month", that opens Statistics on This
  month; the card around it still opens Month view. No ring with nothing spent, nor on the Family side without a
  family.

## App update (decided 2026-11-27, 0.3.3)

Design: `design/spec/screens` (`02-everyday/168` to `170`, `04-you/26` to `30` and `47` to `61`; icon `download`),
lane 09C of `design/spec/flow.md`.
How releases carry it: `docs/releasing.md`, "In-app updates".

- **Where it shows.** A notification "SumBuddy 0.4.0 is ready" (once per version), a banner at the top of You
  ("Update available", Update) and the App version row under More, all opening App update. Not on Home.
- **The check.** Once a day (WorkManager every 12 hours, a 24-hour rule from the last try, plus one at each start), with
  any connection, while "Check for updates" is on. It reads `latest.json` from the newest GitHub release; nothing about
  the person is sent. The switch is on unless another app store installed the app (Obtainium, Orion, F-Droid: any
  installer other than Android's package installer, `adb` or the app itself). Turning it off hides the banner and stops
  a download. "Check now" works whatever the switch.
- **Who is offered it.** A newer version code for this app id, to an app signed with the release key. Debug builds
  read a local folder on the Mac and never the release app (their own id); a build signed with another key is never
  offered one. A build that sets `app.updateReleasesUrl` empty has no check at all.
- **Download and install.** Only on the person's tap; it carries on when the screen closes (a quiet notification
  with the bar and Cancel). The file must match `SHA256SUMS` and be this app's offered version, signed like it, or it
  is deleted ("The download did not match"). The first time, the screen explains Android's "Install unknown apps" and
  opens it; back with it allowed, the step carries on by itself. Android's own dialog then asks; the app opens again
  on the new version. 0.3.2 has no check, so 0.4.0 is the first version offered in the app.

## Lent to friends (decided 2026-12-05, 0.4.0)

The owner asked for it on 2026-12-05: mark a detected payment as lent to a friend, mark money that comes back as repaid,
and a separate section of every loan and person, repaid or not. Design: `design/spec/screens` (02-everyday 244 to 277
and 03-getting-paid-back 33 to 95, with the screens 0.4.0 changed; `design/spec/README.md`, "0.4.0 merged", lists them
and maps the design numbers A 00 to A 22, B 30 to B 46 and C 50 to C 80, and lanes 02D, 05B, 05C and 05D of
`design/spec/flow.md` show how they connect). Code: `lend/` (data) and `ui/screens/lend/`.

Words: a **loan** is one amount lent to one person; a **repayment** is money that came back for one loan; a **lent
payment** is a bank debit the person marked as lent.

- **Phone only.** Loans, people and repayments are three Room tables (version 10: `lend_people`, `lend_loans`,
  `lend_repayments`). They are not group expenses, not part of any balance, never sent to the server, and need no
  sign-in. Sign-out keeps them; "Delete account and data" and an uninstall delete them; there is no backup, so a new
  phone starts without them (the Lent screen says so in its last line).
- **A lent payment gets the status `LENT`** (no new category, no flag). Every total of spending asks for `ADDED`, so a
  lent payment counts nowhere: not in the month's total, Statistics, the CSV, Family or a split. It stays listed, with
  words, in Home's Latest, Activity (All and Me) and Month view's days ("Lent to Rahul", "Not spending"), and Month
  view's "Not counted in spending" has a Lent line. A lent card payment stays on that card's bill.
- **What can be lent:** a rupee debit of the person's own (from SMS or typed), waiting, added or ignored, that is not
  split and not a Card bill payment. The whole payment is lent; its amount and day are the loan's. A lent payment
  cannot be split.
- **Where:** "Lent to a friend" on Home's payment card, Review payments (Ignore, Lent, Add), Add to expenses and
  Expense detail of an added or ignored payment. The "Payment detected" notification is unchanged (three actions at
  most); its tap opens Add to expenses. One modal from every place: who (pick or type; the person the payee names is
  suggested first, then people lent to before, then group friends) and an optional note, then a result screen with
  Undo.
- **Not lent** (Expense detail) and **Delete loan** (Edit loan) put the payment back to the status it had (waiting,
  added or ignored) and delete the loan with its repayments; money in that paid it is plain money in again. The
  payment's category, scope, note and rules are kept untouched while it is lent.
- **Money in is never marked as repaid by itself.** When a new credit looks like a friend paying back (their name or
  UPI ID in the SMS, or exactly what is out on a loan or everything they owe, for money by UPI, bank transfer or an
  unknown way, never a card or wallet refund), a notification
  on the channel "Money you lent" asks; the person says yes, picks another loan or person, or says no. A credit that
  could also settle a group balance asks "a loan" or "the group" (the group matcher steps aside). Money in older than
  a day, or missed, is marked from its Expense detail while a loan is open.
- **Placing a repayment:** money in goes to the chosen loan, then to the same friend's other open loans, oldest
  first; what is left stays plain money in. By hand, a repayment is for one loan, at most what is still out, on a day
  not after today. "Not a repayment" on the money in, Remove on a repayment and Undo take it back.
- **Status of a loan:** Not repaid (nothing back), Part repaid, Repaid (back in full), always in words as well as
  colour. A person is open while they still owe.
- **The Lent section** is entered from Home's Me side (a LENT card, only while something is still to come back) and
  from You > More (always). It shows Still to come back, Lent in all and Got back, chips Open, Repaid and All, then a
  page per person and per loan. A loan's page has Mark as repaid, Add a repayment and Remind; Edit loan holds Delete.
- **Remind** writes a message on the phone and opens Android's share sheet: no link, no server, nothing stored. The
  friend is never told anything by the app, and there are no automatic reminders.
- **Editing a loan:** from a payment only the friend and note change; by hand also the amount (never below what is
  back) and the day. Moving a loan moves its repayments; a person with no loan left is forgotten.
- **Not in 0.4.0:** money the person borrowed, due dates and automatic reminders, loans on another phone or a backup,
  interest, lending part of a payment, and the other suggestions in the last lane of 0.4.0 in `design/spec/flow.md` (05D).

## Distribution and privacy (2026-11-20)

- SumBuddy is not on Google Play. It is open source (GPL-3.0-or-later) and ships as a signed APK on GitHub Releases
  (`akhilux-design/sumbuddy`), which Obtainium and Orion Store read. Checked again on 2026-11-22: Orion Store takes a
  submission from its app; F-Droid's main repository needs a build without Google sign-in and Firebase and, since
  2026-10-16, about 3 months of development (about 2027-02-20 at the earliest); IzzyOnDroid is not a target (its AI
  policy, and it refuses a certificate named "Android Debug"); the release certificate's name is an open decision.
  Steps: `docs/publishing.md`, `docs/releasing.md`.
- The privacy policy is `PRIVACY.md` at the repository root. It is also the policy URL Google's sign-in branding
  needs (`docs/server-setup.md` 7.2).

## Privacy gaps to close after publishing

- Done 2026-11-21: "See the code" is back (You > Privacy and What we've read open the public repository in the
  browser; the Privacy promise says "The code that reads SMS is public."). The address is written once, in the
  `source_code_url` string resource (docs/card-bills.md 3).
- The app does not link the privacy policy yet. A "Privacy policy" row in You > Privacy and a link on the Privacy
  promise need the design and the app changed together.

## Open questions

- What happens to personal expenses when the user moves to a new phone.
- Loans on a new phone: money lent to friends is kept on the phone only and has no backup (0.4.0).
- How refunds are treated.
- Plus features and price.

## Design source

- Figma file (private; `design/spec` is the exported copy anyone can read):
  https://www.figma.com/design/eb0tjEItIpuHkVkKloxqgC/Xpense-Track---Research---Design
- Pages: Flow, Design System, Screens (a Dark board and a Light board, 234 screens each). The Splitwise import states
  are `02-everyday/133` to `144` (2026-11-18 and 20); Family sharing is `06-family/00` to `30` (2026-11-20). The Design
  System page has a Motion section (springs, haptics, patterns), exported as `design/spec/motion.md`.
- An exported copy of the design (tokens, components, screens, icons) lives in `design/`.

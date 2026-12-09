# Trade Guard design system

The app's look: a compact, dark trading-terminal style modelled on Binance's public UI,
with the app's own robot logo. **Style only.**

## The one rule that never bends

Never use Binance's logo, name, wordmark, icons, illustrations, screenshots or copy text,
and never make the app look like it is Binance or affiliated with it. The app keeps its own
name and its own robot logo. Icons are the app's own line drawings.

## Where things live

| What | File | Edit by hand? |
|---|---|---|
| Every colour, size, font, radius, shadow, motion value | `design/tokens.css` | **Yes: the only place** |
| Kotlin copy of the tokens | `app/.../ui/Tokens.kt` | No: `node design/tools/make_tokens.js` (CI checks it) |
| Components (cards, buttons, chips, segment, text) | `app/.../ui/Ui.kt` | Yes, using only `Tokens` / `Ui` roles |
| Master logo (animated) | `design/logo/robot.svg` | Yes |
| All logo/icon files | launcher, notification, header, PNGs | No: `node design/tools/make_icons.js` |
| Line icons | `res/drawable/ic_*.xml` | No: `python3 design/tools/make_line_icons.py` |
| Fonts | `res/font/plex_*.ttf`, `design/fonts/*.woff2` | IBM Plex, SIL Open Font License |
| Visual reference | `design/preview.html` | Yes |
| Where each value came from | `design/binance_extraction.md` | — |
| Old look (to undo) | `design/archive/v0.5.19/` | Never |

Android has no CSS, so `data-theme` maps to the app's own Dark/Light setting
(`Prefs.darkTheme`, default dark) and the tokens become Kotlin constants.

## Colour tokens

| Role | Dark | Light | Used for |
|---|---|---|---|
| `c-bg` | #0B0E11 | #FFFFFF | page |
| `c-surface-1` | #181A20 | #FAFAFA | top bar, bottom tabs, status/nav bars |
| `c-surface-2` | #1E2329 | #FFFFFF | cards, menus, sheets |
| `c-surface-3` | #2B3139 | #F5F5F5 | inputs, secondary buttons, nested boxes, chips |
| `c-border` | #2B3139 | #EAECEF | 1 dp card borders and dividers |
| `c-border-strong` | #373C45 | #CDD1D6 | sheet handle, strong lines |
| `c-text-1` | #EAECEF | #181A20 | main text |
| `c-text-2` | #848E9C | #707A8A | labels, secondary text |
| `c-text-3` | #5E6673 | #CDD1D6 | disabled, hints |
| `c-primary` | #FCD535 | #FCD535 | main button, active state, logo, lock |
| `c-on-primary` | #181A20 | #181A20 | text on yellow |
| `c-up` / `c-down` | #0ECB81 / #F6465D | same | buy, profit / sell, loss |
| `c-info` | #3B82F6 | #3B82F6 | links |
| `c-warn` | #F0B90B | #C99400 | warnings |
| `c-nav-active` | #FCD535 | #181A20 | active bottom tab |
| soft fills | 12 % (light: up to 20 %) of up / down / primary / info | | chip backgrounds |
| `c-glass`, `c-scrim-strong` | 62 % / 88 % of #0B0E11 | same | Buy/Sell glass, hourly lock |

## Type scale (IBM Plex Sans + IBM Plex Sans Arabic)

| Role | Size | Weight | Line height | Used for |
|---|---|---|---|---|
| num-xl | 40 | 600 | 1.1 | hour change %, today's result |
| display | 32 | 600 | 1.2 | trades net result |
| title-md | 20 | 600 | 1.35 | stat values, stepper number |
| title-sm | 16 | 600 | 1.4 | app bar title, card titles |
| body | 14 | 400 | 1.5 | text, buttons' neighbours, list rows |
| body-sm | 13 | 400 | 1.5 | secondary lines |
| caption | 12 | 500 | 1.4 | labels, chips, table cells |
| micro | 11 | 500 | 1.2 | bottom tab labels, table header |
| button | 14 | 600 | 1.0 | every button |

Weights 400, 500 and 600 only. Plex digits are tabular by default, so numbers line up.
Numbers keep their own left-to-right order inside Arabic text; amounts in tables sit on the
end edge.

## Spacing, radius, sizes, motion

- Spacing: 4 dp grid: 4, 8, 12, 16, 24, 32, 48.
- Radius: 2 (segment thumb), 4 (inputs, chips, Buy/Sell), 8 (buttons, cards), 12 (big cards), 16 (sheets), pill (meter bars).
- Heights: buttons 32 / 40 / 48, inputs 48, list rows 48, app bar 56, bottom tabs 56, touch target ≥ 44.
- Icons: 16 / 20 / 24 dp, 1.75 stroke, round ends.
- Elevation: flat. Separation by surface colour and 1 dp borders; only menus and sheets get a soft shadow.
- Motion: 100 / 180 / 280 ms, standard ease (0.4, 0, 0.2, 1). The logo blinks every 17 s, stops when the app is in the background or the phone's animations are off.

## Components

| Component | Spec |
|---|---|
| Top bar | surface-1, 56 dp, blinking yellow robot (28 dp), title title-sm, status chip, settings button; 1 dp divider under it |
| Bottom tabs | surface-1, 56 dp, 24 dp line icons, micro labels; active = nav-active colour and 600 weight |
| Card | surface-2, 1 dp border, radius 8, padding 16, title title-sm in text-1 |
| Primary button | yellow, dark text, 48 dp, radius 8, button type |
| Secondary button | surface-3, text-1, 40 dp, radius 8 |
| Buy / Sell | up / down fill, white text, radius 4 |
| Input | surface-3, no border, radius 4, 48 dp |
| Stepper | input box with two 40 dp square −/+ buttons (surface-2, radius 4) |
| Chip | caption 500, radius 4, padding 8×4; soft fill + colour text (up, down, info) or solid yellow (locked) |
| Segment | surface-3 track, radius 4, chosen part raised on surface-2 with 600 weight |
| Meter | 8 dp pill bars, track surface-3, loss red to one side, profit green to the other |
| Table | header on surface-3, micro labels; amounts end-aligned; result column 600 |
| Menu (header dropdown) | surface-2, border, radius 8, 288 dp wide |
| Glass (after a press) | c-glass with a yellow 1 dp edge, countdown in yellow 600 |
| Hourly lock | c-scrim-strong over the whole screen, card with yellow lock icon and yellow "Leave" button |
| Notification | white robot small icon, yellow accent |
| Empty / error | body-sm in text-2 inside the card where data would be |
| Toast | the system toast (Android does not allow styling it since Android 11) |

## Do and don't

- Do take every value from `Tokens` / `Ui`; add a token to tokens.css first if one is missing.
- Do keep yellow for the single main action and the active state only.
- Do use green and red only for buy/up/profit and sell/down/loss.
- Don't hard-code a colour, size or font in a screen file.
- Don't add shadows to cards; use the border.
- Don't use weights above 600.
- Don't use Binance's logo, name, icons, illustrations or text. Ever.

## Not matched to Binance exactly

See the end of `binance_extraction.md`. In short: values come from published extractions
(binance.com was blocked from this workspace), IBM Plex stands in for Binance's own font,
and several component details were not found and follow the brief.
Light-theme green #0ECB81 on white is low contrast for small text; no light variant was found.

## UI/UX pass (v0.5.41)

- Phone type scale: body 15, captions 13, micro 12, numbers 17/28/40. No hard-coded sizes left in app screens.
- Home: status hero (shield/lock badge, state, last balance read), today % or lock countdown with a time-left bar,
  balance / day start / max stake strip, losing-streak dots, then Today and the performance chart, then a tappable rules card.
- Chart (`ui/Charts.kt` PerfChart): Day = running profit line with a dot per trade; Week/Month = daily bars.
  Touch and drag to read values (haptic tick).
- Trades: summary strip, All / Won / Lost filter, rows with buy/sell badge, day headers with the day's net.
- Statistics: all-time strip, win-rate bar per pair, previous days.
- Setup: hints under each rule, Tools card (glass test, overlay permission, glass check).
- Bottom nav: active tab on a soft yellow pill; new line icons: shield, trend up/down, wallet, coins, info.
- Undo: `git revert` the UI/UX pass commit.

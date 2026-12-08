# Trade Guard

Manual trading discipline assistant. It never places trades.

## Screen Watcher (Android)

Feature 1 (done): profit-target alert. An Accessibility Service reads the Quotex balance text
(read-only) and sends a notification when the balance rises by the target (default 30 USD)
from the session start.

Feature 2 (v0.4): glass layer. The same accessibility service draws see-through
`TYPE_ACCESSIBILITY_OVERLAY` windows that only swallow touches (it never presses anything):
- Hourly stop: the first settled balance of each clock hour is the baseline. At +7% or -3%
  (editable) the whole Quotex screen is covered until the next full hour, with a countdown.
- One press per trade: after a Buy/Sell press (click event, or the balance drop when a trade opens)
  the buttons are covered for the trade time, read from the Quotex Timer field (manual fallback).
- Balance is only "settled" after the last trade's time + 4 s, because Quotex takes the stake
  from the balance when a trade opens.
- Limit: turning the accessibility service off removes the glass. It is a discipline tool, not a hard lock.

Later: chart-rating bar (feature 3).

### Settings (in the app)
- Profit target (USD).
- Package keyword to watch (default `quotex`).
- In code (`core/Prefs.kt`): top-of-screen region where the balance is searched (35%),
  and the jump size that restarts a session (50%, e.g. demo/live switch).

### Build
GitHub Actions builds `TradeGuard.apk` on every push and attaches it to the `latest` release.

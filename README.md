# Trade Guard

Manual trading discipline assistant. It never places trades.

## Screen Watcher (Android)

Feature 1 (done): profit-target alert. An Accessibility Service reads the Quotex balance text
(read-only) and sends a notification when the balance rises by the target (default 30 USD)
from the session start.

Later: glass layer over Buy/Sell (feature 2), chart-rating bar (feature 3).

### Settings (in the app)
- Profit target (USD).
- Package keyword to watch (default `quotex`).
- In code (`core/Prefs.kt`): top-of-screen region where the balance is searched (35%),
  and the jump size that restarts a session (50%, e.g. demo/live switch).

### Build
GitHub Actions builds `TradeGuard.apk` on every push and attaches it to the `latest` release.

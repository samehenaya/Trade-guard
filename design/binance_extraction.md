# Binance style extraction (stage 1)

Date: 2026-12-09. Purpose: style reference only. Trade Assistant uses none of Binance's
logo, name, wordmark, icons, illustrations, screenshots or copy, and must never look
affiliated with it.

## Step A result: direct extraction was NOT possible

The plan was to open Binance's public pages in a headless browser and read computed CSS.
This workspace's network policy refused every Binance host:

| URL tried | Result |
|---|---|
| https://www.binance.com/ | proxy refused (CONNECT 403) |
| https://www.binance.com/en/markets/overview | proxy refused (CONNECT 403) |
| https://www.binance.com/en/trade/BTC_USDT | proxy refused (CONNECT 403) |
| https://www.binance.com/en/fee/schedule | proxy refused (CONNECT 403) |
| https://accounts.binance.com/en/login | proxy refused (CONNECT 403) |
| https://bin.bnbstatic.com/ (Binance's CSS/static host) | proxy refused (CONNECT 403) |

So **no value below was read from binance.com's own CSS by me.** Values marked [S] come
from published third-party extractions of binance.com, quoted with their URL. They agree
with each other on most colours, which raises confidence, but they are still secondary.
To get first-hand values, allow `www.binance.com` and `bin.bnbstatic.com` in the cloud
environment's network settings and stage 1 can be re-run.

### Sources used

- S1: https://www.shadcn.io/design/binance/raw — "frequency analysis (dembrandt) and screenshots" of binance.com; no per-URL attribution.
- S2: https://www.webdesignhot.com/design.md/binance/ — "editorial extraction of publicly observable design tokens from binance.com", dated 2026-05-03; includes shadows and motion.
- S3: https://mobbin.com/colors/brand/binance.md — brand palette (3 colours), updated 2026-10-14.
- S4: https://open-design.ai/plugins/design-system-binance/ — light-theme set; does not name its source and contradicts itself; used only where noted.

## Values, property by property

Legend: **S** = found in a secondary source (which one), **not found** = no source had it,
fallback from the brief used and marked [F] in tokens.css.

### Colours: dark theme

| Role | Brief fallback | Source value | Status | Used |
|---|---|---|---|---|
| Page background | #0B0E11 | #0b0e11 canvas-dark (S1, S2) | S, matches | #0B0E11 |
| Raised surface | #181A20 | not listed as a surface (S1 lists #181a20 as ink/text-on-yellow) | not found as surface | #181A20 [F] |
| Card | #1E2329 | #1e2329 surface-card-dark (S1, S2); "Shark" #1E2329 (S3) | S, matches | #1E2329 |
| Higher surface | #2B3139 | #2b3139 surface-elevated-dark (S1, S2) | S, matches | #2B3139 |
| Border / divider | #2B3139 | #2b3139 hairline-on-dark (S1, S2) | S, matches | #2B3139 |
| Strong border | #373C45 | — | not found | #373C45 [F] |
| Primary text | #EAECEF | #eaecef body (S1, S2) | S, matches | #EAECEF |
| Headline text | — | #ffffff on-dark (S1) | S | #FFFFFF |
| Secondary text | #848E9C | #707a8a muted, #929aa5 muted-strong (S1, S2); #848e9c muted (S4) | conflict | #848E9C [F], see list at end |
| Disabled text | #5E6673 | — | not found | #5E6673 [F] |
| Primary yellow | #FCD535 | #fcd535 primary (S1, S2); "Bright Sun" #FCD535 (S3) | S, matches | #FCD535 |
| Brand / hover yellow | #F0B90B | #f0b90b primary-active (S1, S2) | S, matches | #F0B90B |
| Pressed yellow | #C99400 | pressed = #f0b90b (S1, S2) | differs | #F0B90B |
| Disabled yellow | — | #3a3a1f primary-disabled (S1) | S | #3A3A1F |
| Text on yellow | #181A20 | #181a20 on-primary (S1, S2) | S, matches | #181A20 |
| Buy / up green | #0ECB81 | #0ecb81 trading-up (S1, S2) | S, matches | #0ECB81 |
| Sell / down red | #F6465D | #f6465d trading-down (S1, S2) | S, matches | #F6465D |
| Link / info blue | #1E80FF | #3b82f6 info (S1, S2) | differs | #3B82F6 |

### Colours: light theme

| Role | Brief fallback | Source value | Status | Used |
|---|---|---|---|---|
| Background | #FFFFFF | #ffffff canvas-light (S1, S2) | S, matches | #FFFFFF |
| Surface | #F5F5F5 / #FAFAFA | #f5f5f5 surface-strong-light, #fafafa surface-soft-light (S1, S2) | S, matches | both |
| Border | #EAECEF | #eaecef hairline-on-light (S1, S2) | S, matches | #EAECEF |
| Strong border | — | #cdd1d6 (S1, S2) | S | #CDD1D6 |
| Primary text | #1E2329 | #181a20 text-on-light (S1, S2) | differs | #181A20 |
| Secondary text | #707A8A | #707a8a muted (S1, S2) | S, matches | #707A8A |
| Disabled text | — | — | not found | #CDD1D6 [F] |
| Buy green (light variant) | #02C076 | — | not found | #0ECB81 (same as dark) |
| Sell red (light variant) | #CF304A | — | not found | #F6465D (same as dark) |

### Typography (S1, S2 agree)

Binance's own families (BinanceNova for text, BinancePlex for numbers) are not licensed for
use. Stand-in: IBM Plex Sans + IBM Plex Sans Arabic, weights 400/500/600, open licence (OFL).

| Role | Size | Weight | Line height | Letter spacing | Status |
|---|---|---|---|---|---|
| display-sm | 32 | 600 | 1.2 | 0 | S |
| title-lg | 24 | 600 | 1.3 | 0 | S |
| title-md | 20 | 600 | 1.35 | 0 | S |
| title-sm | 16 | 600 | 1.4 | 0 | S |
| body-md | 14 | 400 | 1.5 | 0 | S |
| body-sm | 13 | 400 | 1.5 | 0 | S |
| caption | 12 | 500 | 1.4 | 0 | S |
| micro (code) | 11 | 500 | 1.2 | 0 | S2 |
| button | 14 | 600 | 1.0 | 0 | S |
| nav link | 14 | 500 | 1.4 | 0 | S |
| number large | 40 | 700 in source, 600 used | 1.1 | -0.3px | S, weight capped |
| number md | 16 | 500 | 1.4 | 0, tabular | S |
| number sm | 14 | 500 | 1.4 | 0, tabular | S |

Hero sizes (48 to 64 px) exist on the marketing site; not used in a phone app.

### Shape, spacing, elevation, motion

| Property | Value | Status |
|---|---|---|
| Spacing scale | 4, 8, 12, 16, 24, 32, 48 | S1, S2 |
| Radius | 2, 4, 6, 8, 12, pill | S1, S2 |
| Sheet radius | 16 | not found [F] |
| Primary button | height 40, padding 12 × 24, radius 8 | S1 (radius from brief) |
| Small pill button | height 28, padding 6 × 16 | S1 |
| Buy/Sell buttons | radius 4, padding 8 × 20 | S1 |
| Button heights 32 / 48 | — | not found [F] |
| Input | height 40, padding 10 × 16 | S1 |
| Markets table row | 12 px vertical padding (≈ 40 px row) | S1 |
| Top bar (web) | 64 px | S1, S2 |
| Phone app bar, bottom nav | — | not found; Android standard 56 px |
| Shadow standard (dark) | 0 8px 24px -8px rgba(0,0,0,.20) | S2 |
| Shadow elevated (dark) | 0 16px 32px -16px rgba(0,0,0,.30) | S2 |
| Shadow (light) | 0 3px 5px 0 rgba(32,32,37,.05) | S4 only |
| Focus ring | 0 0 0 2px rgba(59,130,246,.5) | S1, S2 |
| Motion durations | 100 / 180 / 280 ms | S2 |
| Easing | cubic-bezier(.4,0,.2,1) standard, (.2,0,0,1) emphasized | S2 |
| Tabs, chips, badges, toggles, tooltips, modals, bottom sheets, toasts, skeletons | — | not found; built from the tokens above |
| Chart / candle colours | up #0ECB81, down #F6465D | S (same as trading colours); grid = border colour per brief |
| Icons | thin outline 1.5–2 px | not found; brief |

## Not matched exactly (summary)

1. Nothing was read first-hand from binance.com (network policy blocked it).
2. Dark secondary text: brief #848E9C vs sources #707A8A / #929AA5. Kept #848E9C.
3. Pressed yellow: brief #C99400, sources say #F0B90B. Used #F0B90B.
4. Info blue: brief #1E80FF, sources say #3B82F6. Used #3B82F6.
5. Light primary text: brief #1E2329, sources say #181A20. Used #181A20.
6. Light-theme green/red variants (#02C076, #CF304A): not found; same colours as dark used.
7. Disabled text (both themes), strong dark border, sheet radius, 32/48 px heights,
   phone bar heights, and every component detail beyond buttons/inputs/rows: not found.
8. Font: IBM Plex instead of Binance's own fonts; large number weight 600 instead of 700.

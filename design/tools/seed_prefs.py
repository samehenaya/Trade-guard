#!/usr/bin/env python3
"""Writes a sample shared_prefs file so screenshots show a realistic screen.
Sample numbers only (demo). Usage: seed_prefs.py <now_epoch_s> <lang en|ar> <dark 1|0> <out.xml>"""
import struct, sys
from datetime import datetime, timezone, timedelta
now, lang, dark, out = int(sys.argv[1]), sys.argv[2], sys.argv[3] == '1', sys.argv[4]
bits = lambda d: struct.unpack('<q', struct.pack('<d', d))[0]
hour_ms = now // 3600 * 3600 * 1000
t = datetime.fromtimestamp(now, timezone.utc)
day = t.date().isoformat(); y1 = (t - timedelta(days=1)).date().isoformat(); y2 = (t - timedelta(days=2)).date().isoformat()
h = t.hour
hours = [(y2, 14, 1000.0, 1072.4, 'tp', 6), (y2, 15, 1072.4, 1060.1, '', 3),
         (y1, 20, 1060.1, 1028.3, 'sl', 5), (y1, 21, 1028.3, 1041.0, '', 2)]
for i, (a, b, r, n) in enumerate([(1041.0, 1056.2, '', 4), (1056.2, 1024.6, 'sl', 5), (1024.6, 1000.0, '', 3)]):
    hours.append((day, (h - 3 + i) % 24, a, b, r, n))
hour_log = '\n'.join(f'{d}|{hh}|{a}|{b}|{r}|{n}' for d, hh, a, b, r, n in hours)
trades = []
base = now * 1000
for k, (pair, pay, sec, d, stake, profit, st) in enumerate([
        ('EUR/USD', 92, 60, 'BUY', 5.0, 4.6, 'win'), ('GBP/JPY', 88, 30, 'SELL', 5.0, -5.0, 'loss'),
        ('AUD/CAD', 90, 60, 'BUY', 10.0, 9.0, 'win'), ('USD/CHF', 85, 120, 'SELL', 5.0, 0.0, 'unknown'),
        ('EUR/GBP', 91, 60, 'BUY', 5.0, 4.55, 'win')]):
    trades.append(f'{base - (6 - k) * 300000}|{pair}|{pay}|{sec}|{d}|{stake}|1000.0|{profit}|{st}')
xml = f"""<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="language">{lang}</string>
    <boolean name="dark_theme" value="{'true' if dark else 'false'}" />
    <long name="notified_update" value="999999" />
    <long name="last_balance" value="{bits(1038.4)}" />
    <long name="last_seen_at" value="{base}" />
    <long name="hg_start" value="{hour_ms}" />
    <long name="hg_base" value="{bits(1000.0)}" />
    <long name="hg_until" value="0" />
    <string name="hg_reason"></string>
    <int name="last_timer_sec" value="60" />
    <long name="buttons_seen_at" value="{base}" />
    <set name="watched_packages"><string>com.android.chrome</string></set>
    <string name="recent_apps">com.android.chrome|Chrome</string>
    <string name="hour_log">{hour_log}</string>
    <string name="trade_log">{chr(10).join(trades)}</string>
</map>
"""
open(out, 'w').write(xml)

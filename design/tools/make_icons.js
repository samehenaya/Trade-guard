#!/usr/bin/env node
/*
 * Makes EVERY logo and icon file from the one master robot (design/logo/robot.svg)
 * and the colours in design/tokens.css. Never hand-edit the outputs; change the master
 * or the tokens and run again:
 *
 *     node design/tools/make_icons.js
 *
 * Needs Playwright (pre-installed in the Claude workspace) to render PNGs.
 *
 * Outputs
 *   design/logo/robot-static.svg            static master (no style, eyes open)
 *   design/logo/png/*.png                   16/32 favicon-size checks, 180, 192, 512,
 *                                            maskable 512, badge 96, launcher 512, og 1200x630
 *   app/src/main/res/drawable/ic_robot.xml          plain robot, tinted in code (header, menus)
 *   app/src/main/res/drawable/robot_blink.xml       same robot, eyes blink (animated vector)
 *   app/src/main/res/drawable/ic_stat.xml           notification icon (white on transparent)
 *   app/src/main/res/drawable/ic_launcher.xml       dark robot on a yellow rounded tile
 *   app/src/main/res/drawable/ic_launcher_foreground.xml / _monochrome.xml  adaptive layers
 *   app/src/main/res/mipmap-anydpi-v26/ic_launcher.xml, ic_launcher_round.xml
 *   app/src/main/res/values/ic_launcher_colors.xml
 */
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const ROOT = path.resolve(__dirname, '..', '..');
const LOGO = path.join(ROOT, 'design', 'logo');
const RES = path.join(ROOT, 'app', 'src', 'main', 'res');

// ---------- read master + tokens ----------
const master = fs.readFileSync(path.join(LOGO, 'robot.svg'), 'utf8');
const shapes = [];   // { d, eye: 'l'|'r'|null }
for (const m of master.matchAll(/<path d="([^"]+)"\/>/g)) shapes.push({ d: m[1], eye: null });
for (const m of master.matchAll(/<rect class="eye (l|r)" x="(\d+)" y="(\d+)" width="(\d+)" height="(\d+)"\/>/g)) {
  const [x, y, w, h] = m.slice(2).map(Number);
  shapes.push({ d: `M${x} ${y}H${x + w}V${y + h}H${x}Z`, eye: m[1], cx: x + w / 2, cy: y + h / 2 });
}
if (shapes.length !== 6) throw new Error('master SVG: expected 4 paths + 2 eyes, got ' + shapes.length);

const tokens = fs.readFileSync(path.join(ROOT, 'design', 'tokens.css'), 'utf8');
const tok = (name) => { const m = tokens.match(new RegExp(`${name}:\\s*(#[0-9A-Fa-f]{6})`)); if (!m) throw new Error('token ' + name); return m[1].toUpperCase(); };
const YELLOW = tok('--c-primary');       // #FCD535
const INK = tok('--c-on-primary');       // #181A20
const BG = tok('--c-bg');                // #0B0E11 (first = dark theme)

// Robot outline box in master units (from the paths: x 413..934, y 105..637)
const BOX = { x0: 413, x1: 934, y0: 105, y1: 637 };
const BOX_W = BOX.x1 - BOX.x0, BOX_H = BOX.y1 - BOX.y0;

const r2 = (v) => Math.round(v * 1000) / 1000;

(async () => {
  const browser = await chromium.launch();
  const page = await browser.newPage();

  // ---------- optical centre: halfway between box centre and ink centre of mass ----------
  const mass = await page.evaluate(({ ds, box }) => {
    const c = document.createElement('canvas'); c.width = 1000; c.height = 1000;
    const g = c.getContext('2d'); g.fillStyle = '#000';
    for (const d of ds) g.fill(new Path2D(d));
    const px = g.getImageData(0, 0, 1000, 1000).data; let sx = 0, sy = 0, n = 0;
    for (let y = box.y0; y < box.y1; y++) for (let x = box.x0; x < box.x1; x++) if (px[(y * 1000 + x) * 4 + 3] > 127) { sx += x; sy += y; n++; }
    return { x: sx / n, y: sy / n };
  }, { ds: shapes.map((s) => s.d), box: BOX });
  const OPT = { x: (BOX.x0 + BOX.x1) / 2, y: ((BOX.y0 + BOX.y1) / 2 + mass.y) / 2 };
  console.log('ink centre', mass, 'optical centre', OPT);

  // Place the robot in an S x S square at a given share of its height.
  const fit = (S, share) => { const k = (share * S) / BOX_H; return { k, tx: S / 2 - OPT.x * k, ty: S / 2 - OPT.y * k }; };

  // ---------- SVG outputs ----------
  const staticSvg = (fill = 'currentColor') =>
    `<svg xmlns="http://www.w3.org/2000/svg" viewBox="400 95 546 556" width="546" height="556">\n  <g fill="${fill}">\n` +
    shapes.map((s) => `    <path d="${s.d}"/>`).join('\n') + `\n  </g>\n</svg>\n`;
  fs.writeFileSync(path.join(LOGO, 'robot-static.svg'), staticSvg());

  const squareSvg = (S, share, fill, tile, radius = 0) => {
    const { k, tx, ty } = fit(S, share);
    const bg = tile ? `<rect width="${S}" height="${S}" rx="${radius}" fill="${tile}"/>` : '';
    return `<svg xmlns="http://www.w3.org/2000/svg" width="${S}" height="${S}" viewBox="0 0 ${S} ${S}">${bg}<g fill="${fill}" transform="translate(${r2(tx)} ${r2(ty)}) scale(${r2(k)})">${shapes.map((s) => `<path d="${s.d}"/>`).join('')}</g></svg>`;
  };

  // ---------- PNG outputs ----------
  const pngDir = path.join(LOGO, 'png'); fs.mkdirSync(pngDir, { recursive: true });
  async function png(name, svg, w, h = w, transparent = false) {
    await page.setViewportSize({ width: w, height: h });
    await page.setContent(`<html><body style="margin:0;background:transparent">${svg}</body></html>`);
    await page.screenshot({ path: path.join(pngDir, name), omitBackground: transparent, clip: { x: 0, y: 0, width: w, height: h } });
  }
  await png('favicon-16.png', squareSvg(16, 0.80, YELLOW, BG, 3), 16, 16, true);
  await png('favicon-32.png', squareSvg(32, 0.80, YELLOW, BG, 6), 32, 32, true);
  await png('icon-180.png', squareSvg(180, 0.62, YELLOW, BG), 180);
  await png('icon-192.png', squareSvg(192, 0.62, YELLOW, BG), 192);
  await png('icon-512.png', squareSvg(512, 0.62, YELLOW, BG), 512);
  await png('maskable-512.png', squareSvg(512, 0.48, YELLOW, BG), 512);
  await png('launcher-512.png', squareSvg(512, 0.62, INK, YELLOW, 112), 512, 512, true);
  await png('badge-96.png', squareSvg(96, 0.80, '#FFFFFF', null), 96, 96, true);
  {
    const W = 1200, H = 630, { k, tx, ty } = fit(H, 0.62);
    const og = `<svg xmlns="http://www.w3.org/2000/svg" width="${W}" height="${H}"><rect width="${W}" height="${H}" fill="${BG}"/>` +
      `<g fill="${YELLOW}" transform="translate(${r2(tx + (W - H) / 2)} ${r2(ty)}) scale(${r2(k)})">${shapes.map((s) => `<path d="${s.d}"/>`).join('')}</g></svg>`;
    await png('og-1200x630.png', og, W, H);
  }
  // Size check sheet: the robot at 16 and 32 px, scaled up 8x without smoothing
  await page.setViewportSize({ width: 400, height: 140 });
  await page.setContent(`<body style="margin:0;background:#888;display:flex;gap:12px;padding:6px">
    <img src="data:image/png;base64,${fs.readFileSync(path.join(pngDir, 'favicon-16.png')).toString('base64')}" style="width:128px;image-rendering:pixelated">
    <img src="data:image/png;base64,${fs.readFileSync(path.join(pngDir, 'favicon-32.png')).toString('base64')}" style="width:128px;image-rendering:pixelated">
    <img src="data:image/png;base64,${fs.readFileSync(path.join(pngDir, 'launcher-512.png')).toString('base64')}" style="width:128px"></body>`);
  await page.screenshot({ path: path.join(pngDir, 'size-check.png') });
  await browser.close();

  // ---------- Android vector drawables ----------
  const HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- Generated by design/tools/make_icons.js from design/logo/robot.svg. Do not edit. -->\n';
  const vecPaths = (fill, ind) => shapes.map((s) => `${ind}<path android:fillColor="${fill}" android:pathData="${s.d}" />`).join('\n');
  const vector = (dp, S, share, fill, extra = '') => {
    const { k, tx, ty } = fit(S, share);
    return HEAD + `<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    android:width="${dp}dp" android:height="${dp}dp"\n    android:viewportWidth="${S}" android:viewportHeight="${S}">\n${extra}` +
      `    <group android:translateX="${r2(tx)}" android:translateY="${r2(ty)}" android:scaleX="${r2(k)}" android:scaleY="${r2(k)}">\n${vecPaths(fill, '        ')}\n    </group>\n</vector>\n`;
  };
  const dr = path.join(RES, 'drawable');
  fs.writeFileSync(path.join(dr, 'ic_robot.xml'), vector(24, 24, 0.92, '#FFFFFF'));          // tinted in code
  fs.writeFileSync(path.join(dr, 'ic_stat.xml'), vector(24, 24, 0.80, '#FFFFFF'));           // notification
  fs.writeFileSync(path.join(dr, 'ic_launcher_foreground.xml'), vector(108, 108, 0.48, INK));
  fs.writeFileSync(path.join(dr, 'ic_launcher_monochrome.xml'), vector(108, 108, 0.48, '#FFFFFF'));
  fs.writeFileSync(path.join(dr, 'ic_launcher.xml'), vector(48, 48, 0.62, INK,
    `    <path android:fillColor="${YELLOW}" android:pathData="M10.5 0H37.5A10.5 10.5 0 0 1 48 10.5V37.5A10.5 10.5 0 0 1 37.5 48H10.5A10.5 10.5 0 0 1 0 37.5V10.5A10.5 10.5 0 0 1 10.5 0Z" />\n`));

  // Blinking robot: same drawing, each eye in its own group so its height can be animated.
  {
    const S = 24, { k, tx, ty } = fit(S, 0.92);
    const body = shapes.filter((s) => !s.eye).map((s) => `            <path android:fillColor="#FFFFFF" android:pathData="${s.d}" />`).join('\n');
    const eyes = shapes.filter((s) => s.eye).map((s) =>
      `            <group android:name="eye_${s.eye}" android:pivotX="${s.cx}" android:pivotY="${s.cy}">\n                <path android:fillColor="#FFFFFF" android:pathData="${s.d}" />\n            </group>`).join('\n');
    // Same timing as the master CSS: 17 s loop, double blink, left eye has one extra blink.
    const R = [[0, 1], [.14, 1], [.148, .08], [.156, 1], [.164, .08], [.172, 1], [.61, 1], [.618, .08], [.626, 1], [.634, .08], [.642, 1], [.86, 1], [.868, .08], [.876, 1], [.884, .08], [.892, 1], [1, 1]];
    const Lk = [[0, 1], [.14, 1], [.148, .08], [.156, 1], [.164, .08], [.172, 1], [.38, 1], [.388, .08], [.405, 1], [.61, 1], [.618, .08], [.626, 1], [.634, .08], [.642, 1], [.86, 1], [.868, .08], [.876, 1], [.884, .08], [.892, 1], [1, 1]];
    const anim = (kf) => `<objectAnimator android:duration="17000" android:repeatCount="infinite" android:interpolator="@android:interpolator/linear">
                <propertyValuesHolder android:propertyName="scaleY" android:valueType="floatType">
${kf.map(([f, v]) => `                    <keyframe android:fraction="${f}" android:value="${v}" />`).join('\n')}
                </propertyValuesHolder>
            </objectAnimator>`;
    const avd = HEAD + `<animated-vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt">
    <aapt:attr name="android:drawable">
        <vector android:width="24dp" android:height="24dp" android:viewportWidth="${S}" android:viewportHeight="${S}">
            <group android:translateX="${r2(tx)}" android:translateY="${r2(ty)}" android:scaleX="${r2(k)}" android:scaleY="${r2(k)}">
${body.replace(/^ {12}/gm, '                ')}
${eyes.replace(/^ {12}/gm, '                ')}
            </group>
        </vector>
    </aapt:attr>
    <target android:name="eye_l">
        <aapt:attr name="android:animation">
            ${anim(Lk)}
        </aapt:attr>
    </target>
    <target android:name="eye_r">
        <aapt:attr name="android:animation">
            ${anim(R)}
        </aapt:attr>
    </target>
</animated-vector>
`;
    fs.writeFileSync(path.join(dr, 'robot_blink.xml'), avd);
  }

  const mip = path.join(RES, 'mipmap-anydpi-v26'); fs.mkdirSync(mip, { recursive: true });
  const adaptive = HEAD + `<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@drawable/ic_launcher_foreground" />
    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />
</adaptive-icon>
`;
  fs.writeFileSync(path.join(mip, 'ic_launcher.xml'), adaptive);
  fs.writeFileSync(path.join(mip, 'ic_launcher_round.xml'), adaptive);
  fs.writeFileSync(path.join(RES, 'values', 'ic_launcher_colors.xml'),
    HEAD + `<resources>\n    <color name="ic_launcher_background">${YELLOW}</color>\n</resources>\n`);
  console.log('done');
})();

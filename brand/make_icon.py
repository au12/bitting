# Draws brand/icon.svg: a Schlage-style brass key with real 100-degree pin cuts (bitting 2-6-1-7-3-5).
# python3 brand/make_icon.py, then export icon.png (512) and Resources/AppIcon.png (1024) from it.
import math, cairosvg
y0 = 440          # uncut top of blade
yb = 574          # bottom of blade
step = 5.6
d0 = 5
cuts = [2, 6, 1, 7, 3, 5]
centers = [500 + i * 62 for i in range(6)]
slope = math.tan(math.radians(50))   # 100-degree cuts
flat = 5
tipstart = 840
def top(x):
    y = y0
    for c, d in zip(centers, cuts):
        depth = d0 + d * step
        yy = y0 + depth - max(0, abs(x - c) - flat) / slope
        y = max(y, yy)
    if x > tipstart:  # tip slopes down
        y = max(y, y0 + (x - tipstart) * 1.25)
    return y
pts = []
x = 440.0
while x <= 872:
    pts.append((x, top(x))); x += 1
# blade outline: shoulder stop notch at 440, top profile, tip, bottom back to bow
blade = f"M 432 {y0-14} L 440 {y0-14} L 440 {y0} " + " ".join(f"L {px:.1f} {py:.1f}" for px, py in pts)
blade += f" L 880 {yb-20} L 866 {yb} L 432 {yb} Z"
# Schlage-style bow: wide rounded head, flatter top and bottom, tapering into the shoulder
bow = ("M 440 430 C 420 400 405 362 360 352 L 230 344 C 170 340 140 400 140 512 "
       "C 140 624 170 684 230 680 L 360 672 C 405 662 420 624 440 594 Z")
hole = "M 205 512 m -36 0 a 36 36 0 1 0 72 0 a 36 36 0 1 0 -72 0 Z"
svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 1024 1024">
  <defs>
    <linearGradient id="bg" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#24344d"/><stop offset="1" stop-color="#111926"/></linearGradient>
    <linearGradient id="brass" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#f8e3a3"/><stop offset="0.45" stop-color="#dcb257"/><stop offset="1" stop-color="#a77a2c"/></linearGradient>
    <linearGradient id="brassBow" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#f8e3a3"/><stop offset="0.55" stop-color="#d8ab4e"/><stop offset="1" stop-color="#9f7228"/></linearGradient>
    <filter id="sh" x="-20%" y="-20%" width="140%" height="140%"><feDropShadow dx="0" dy="14" stdDeviation="16" flood-color="#000" flood-opacity="0.45"/></filter>
  </defs>
  <rect x="100" y="100" width="824" height="824" rx="185" fill="url(#bg)"/>
  <g transform="translate(512 512) rotate(-30) scale(1.0) translate(-505 -512)">
    <g filter="url(#sh)">
      <path d="{blade}" fill="url(#brass)"/>
      <path d="{bow} {hole}" fill="url(#brassBow)" fill-rule="evenodd"/>
    </g>
    <clipPath id="bladeClip"><path d="{blade}"/></clipPath>
    <!-- keyway grooves milled along the blade -->
    <g clip-path="url(#bladeClip)">
    <path d="M 450 {y0+76} L 860 {y0+76}" stroke="#8a6020" stroke-width="9" stroke-linecap="round" opacity="0.55"/>
    <path d="M 450 {y0+84} L 858 {y0+84}" stroke="#fbe9b4" stroke-width="3" opacity="0.5"/>
    <path d="M 450 {yb-18} L 850 {yb-18}" stroke="#8a6020" stroke-width="6" stroke-linecap="round" opacity="0.4"/>
    </g>
    <!-- raised rim on the bow -->
    <path d="M 432 446 C 414 418 400 380 358 372 L 234 365 C 184 362 162 414 162 512 C 162 610 184 662 234 659 L 358 652 C 400 644 414 606 432 578"
          fill="none" stroke="#fbe9b4" stroke-width="5" opacity="0.45"/>
    <path d="M 205 512 m -36 0 a 36 36 0 1 0 72 0" fill="none" stroke="#7d5a1e" stroke-width="5" opacity="0.6"/>
  </g>
</svg>'''
open('brand/icon.svg', 'w').write(svg)
cairosvg.svg2png(bytestring=svg.encode(), write_to='icon.png', output_width=512, output_height=512)

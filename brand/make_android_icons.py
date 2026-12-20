# Makes the Android launcher icon from brand/icon.svg: an adaptive icon whose foreground is the key (scaled into the
# 66 dp safe zone), a navy gradient background (a vector drawable in the app) and a white monochrome key for themed
# icons. Also copies the full icon for the in-app header. Run from the repo root: python3 brand/make_android_icons.py
import re, cairosvg, shutil
src = open('brand/icon.svg').read()
fg = re.sub(r'<rect[^>]*/>', '', src).replace('scale(1.0)', 'scale(0.78)')
mono = fg.replace('url(#brass)', '#ffffff').replace('url(#brassBow)', '#ffffff').replace(' filter="url(#sh)"', '')
mono = re.sub(r'<g clip-path=.*?</g>', '', mono, flags=re.S)               # no grooves
mono = re.sub(r'<!-- raised rim.*?</g>\s*</svg>', '</g>\n</svg>', mono, flags=re.S)  # no rim lines
res = 'apps/android/app/src/main/res'
for folder, px in [('mdpi', 108), ('hdpi', 162), ('xhdpi', 216), ('xxhdpi', 324), ('xxxhdpi', 432)]:
    cairosvg.svg2png(bytestring=fg.encode(), write_to=f'{res}/mipmap-{folder}/ic_launcher_foreground.png', output_width=px, output_height=px)
    cairosvg.svg2png(bytestring=mono.encode(), write_to=f'{res}/mipmap-{folder}/ic_launcher_monochrome.png', output_width=px, output_height=px)
cairosvg.svg2png(bytestring=src.encode(), write_to=f'{res}/drawable-nodpi/bitting_logo.png', output_width=384, output_height=384)
print('ok')

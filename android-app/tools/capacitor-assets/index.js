#!/usr/bin/env node
// Gerador local de icones/splash Android a partir de assets/*.png usando Pillow.
const { execFileSync } = require('child_process');
const py = `
from PIL import Image
import os
res = 'android/app/src/main/res'
icon = Image.open('assets/icon.png').convert('RGBA')
fg = Image.open('assets/icon-foreground.png').convert('RGBA')
bg = Image.open('assets/icon-background.png').convert('RGBA')
splash = Image.open('assets/splash.png').convert('RGBA')
splash_dark = Image.open('assets/splash-dark.png').convert('RGBA')
dens = {'ldpi':36,'mdpi':48,'hdpi':72,'xhdpi':96,'xxhdpi':144,'xxxhdpi':192}
for d, s in dens.items():
    out = os.path.join(res, 'mipmap-' + d)
    os.makedirs(out, exist_ok=True)
    icon.resize((s,s), Image.LANCZOS).save(os.path.join(out,'ic_launcher.png'))
    icon.resize((s,s), Image.LANCZOS).save(os.path.join(out,'ic_launcher_round.png'))
    f = int(s*2.25)
    fg.resize((f,f), Image.LANCZOS).save(os.path.join(out,'ic_launcher_foreground.png'))
    bg.resize((f,f), Image.LANCZOS).save(os.path.join(out,'ic_launcher_background.png'))
for name, img in [('drawable', splash), ('drawable-night', splash_dark),
                  ('drawable-port-mdpi', splash), ('drawable-land-mdpi', splash)]:
    out = os.path.join(res, name)
    os.makedirs(out, exist_ok=True)
    img.resize((1080,1080), Image.LANCZOS).save(os.path.join(out,'splash.png'))
print('icones e splash gerados')
`;
execFileSync('python3', ['-c', py], { stdio: 'inherit' });

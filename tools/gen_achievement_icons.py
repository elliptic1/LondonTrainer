#!/usr/bin/env python3
"""Render the fourteen Play Games achievement icons, in the launcher icon's emerald, ivory and gold.

Run: python3 -I tools/gen_achievement_icons.py
Requires CairoSVG and Pillow (pip install cairosvg pillow). Writes design/achievements/<name>.png, one per
achievement_<name> in res/values/games.xml. Play Console wants 512x512 and makes the locked version itself.
"""
import math
from pathlib import Path
import cairosvg
from PIL import Image

OUT = Path(__file__).resolve().parent.parent / 'design/achievements'
GOLD, DARK, CREAM = '#D4A657', '#164637', '#FFF5DB'

# Drawn in the launcher icon's space: 80 units across, centered on 54,54. Google may crop to a circle.
CHECK = '<path fill="none" stroke="{}" stroke-width="8" stroke-linecap="round" stroke-linejoin="round" d="M42 55 L51 64 L67 45"/>'.format('url(#ivory)')
FLAME = ('<path fill="url(#ivory)" d="M55 34 C57 42 67 47 67 58 C67 66 61 72 54 72 C47 72 41 66 41 58 C41 52 44 48 47 45 C48 49 50 50 51 50 C53 46 52 39 55 34 Z"/>'
         f'<path fill="{GOLD}" d="M55 52 C56 56 60 58 60 63 C60 67 57 69.5 54 69.5 C51 69.5 48 67 48 63 C48 58 53 57 55 52 Z"/>')
FOOT = f'<rect x="41" y="66" width="26" height="4" rx="2" fill="{GOLD}"/><rect x="38" y="70" width="32" height="5" rx="2" fill="{CREAM}"/>'
PAWN = '<path fill="url(#ivory)" d="M54 33 A7.5 7.5 0 0 1 58.6 46.4 L62 46.4 L62 50 L57.5 50 C57.5 57 60 62 64 66 L44 66 C48 62 50.5 57 50.5 50 L46 50 L46 46.4 L49.4 46.4 A7.5 7.5 0 0 1 54 33 Z"/>' + FOOT
ROOK = '<path fill="url(#ivory)" d="M42 35 H47 V39 H51.5 V35 H56.5 V39 H61 V35 H66 V45 L62 48 L63.5 66 H44.5 L46 48 L42 45 Z"/>' + FOOT
CROWN = (f'<path fill="url(#ivory)" d="M39 43 L47 52 L54 38 L61 52 L69 43 L65.5 65 H42.5 Z"/>'
         f'<circle cx="39" cy="42" r="2.6" fill="{GOLD}"/><circle cx="54" cy="37" r="3" fill="{GOLD}"/><circle cx="69" cy="42" r="2.6" fill="{GOLD}"/>'
         f'<rect x="42" y="66.5" width="24" height="4.5" rx="2" fill="{GOLD}"/>')
BOARD = f'<rect x="36" y="36" width="36" height="36" rx="3" fill="{GOLD}"/>' + ''.join(
    f'<rect x="{38 + 4 * c}" y="{38 + 4 * r}" width="4" height="4" fill="{CREAM if (r + c) % 2 == 0 else DARK}"/>'
    for r in range(8) for c in range(8))
IVORY_LINE = 'fill="none" stroke="url(#ivory)" stroke-linecap="round" stroke-linejoin="round"'
SETUP = f'<path fill="url(#ivory)" d="M36 58 L54 40 L72 58 L64.5 58 L54 47.5 L43.5 58 Z"/><path fill="{GOLD}" d="M40 70 L54 56 L68 70 Z"/>'  # the d4, e3, c3 pawn triangle
LOCK = (f'<path {IVORY_LINE} stroke-width="5" d="M45 51 V45 A9 9 0 0 1 63 45 V51"/>'
        f'<rect x="40" y="50" width="28" height="22" rx="4" fill="url(#ivory)"/><circle cx="54" cy="59" r="3.2" fill="{DARK}"/><rect x="52.6" y="60" width="2.8" height="7" rx="1.4" fill="{DARK}"/>')
FORK = (f'<path {IVORY_LINE} stroke-width="6" d="M54 73 V60 C54 52 43 52 43 42"/><path fill="none" stroke="{GOLD}" stroke-width="6" stroke-linecap="round" d="M54 60 C54 52 65 52 65 42"/>'
        f'<path fill="url(#ivory)" d="M43 33 L50.5 43.5 H35.5 Z"/><path fill="{GOLD}" d="M65 33 L72.5 43.5 H57.5 Z"/>')
BRANCHED = f'<g transform="translate(-5 -3)">{FORK}</g><circle cx="68" cy="66" r="9.5" fill="{DARK}"/><path {IVORY_LINE} stroke-width="4" d="M63 66 L67 70 L73.5 61.5"/>'
RETURN = (f'<path {IVORY_LINE} stroke-width="6" d="M42.5 62 A14 14 0 1 0 42 47"/><path fill="url(#ivory)" d="M34.5 45 L48.5 50 L38 59 Z" transform="rotate(-18 41 50)"/>'
          f'<circle cx="54" cy="55" r="5" fill="{GOLD}"/>')
BOLT = '<path fill="url(#ivory)" d="M58 33 L41 58 H52 L49 75 L67 49 H56 Z"/>'


def ring(share=1.0):
    """A gold ring, filled clockwise from the top like the readiness ring on the home screen."""
    length = 2 * math.pi * 31
    track = f'<circle cx="54" cy="54" r="31" fill="none" stroke="{DARK}" stroke-width="3.4"/>'
    return track + (f'<circle cx="54" cy="54" r="31" fill="none" stroke="{GOLD}" stroke-width="3.4" stroke-linecap="round" '
                    f'stroke-dasharray="{length * share:.2f} {length:.2f}" transform="rotate(-90 54 54)"/>')


def dots(count):
    """One gold dot for each thing counted."""
    size = min(2.6, 0.36 * 2 * math.pi * 31 / count)
    turn = [2 * math.pi * i / count - math.pi / 2 for i in range(count)]
    return ''.join(f'<circle cx="{54 + 31 * math.cos(t):.2f}" cy="{54 + 31 * math.sin(t):.2f}" r="{size:.2f}" fill="{GOLD}"/>' for t in turn)


ICONS = {
    'first_line': ring() + PAWN,
    'full_setup': dots(8) + SETUP,
    'clean_line': ring() + CHECK,
    'hard_line': ring() + LOCK,
    'clean_branch': ring() + BRANCHED,
    'adjust_50': dots(50) + FORK,
    'recall_50': dots(50) + BOARD,
    'long_term_25': dots(25) + ROOK,
    'comeback': ring() + RETURN,
    'ready_50': ring(0.5) + CROWN,
    'blitz_10': dots(10) + BOLT,
    'blitz_30': dots(30) + BOLT,
    'streak_7': dots(7) + FLAME,
    'streak_30': dots(30) + FLAME,
}


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for name, art in ICONS.items():
        svg = f'''<svg xmlns="http://www.w3.org/2000/svg" viewBox="14 14 80 80">
<defs>
 <linearGradient id="bg" gradientUnits="userSpaceOnUse" x1="8" y1="0" x2="100" y2="108"><stop offset="0%" stop-color="#20634F"/><stop offset="100%" stop-color="#0A2B27"/></linearGradient>
 <linearGradient id="ivory" gradientUnits="userSpaceOnUse" x1="43" y1="28" x2="69" y2="76"><stop offset="0%" stop-color="#FFF9E9"/><stop offset="100%" stop-color="#DED9BF"/></linearGradient>
</defs>
<path fill="url(#bg)" d="M0 0H108V108H0Z"/>
<path fill="#fff" opacity=".035" d="M54 0H108V54H54Z M0 54H54V108H0Z"/>
{art}
</svg>'''
        path = OUT / f'{name}.png'
        cairosvg.svg2png(bytestring=svg.encode(), write_to=str(path), output_width=512, output_height=512)
        with Image.open(path) as rendered:
            rgb = rendered.convert('RGB')
        rgb.save(path, optimize=True)
    print(f'Generated {len(ICONS)} achievement icons in {OUT}.')


if __name__ == '__main__':
    main()

"""Build the web resources directly from Android 0.5, with no third-party packages."""
import json
from pathlib import Path
import re
from shutil import copy, copytree
import xml.etree.ElementTree as xml

main = Path('../../app/src/main')
theme = main / 'kotlin/tech/levian/body/ui/theme'
data = Path('../../core/data/src/main/assets')
public = Path('public')
generated = Path('src/generated')
generated.mkdir(parents=True, exist_ok=True)
public.mkdir(exist_ok=True)
copytree(data / 'media', public / 'media', dirs_exist_ok=True)
program = Path('../program')
for image in (program / 'media').glob('*.webp'):
    copy(image, public / 'media')
sources = public / 'media/manifest.json'
sources.write_text(json.dumps(json.loads(sources.read_text()) +
                              json.loads((program / 'media/manifest.json').read_text()), ensure_ascii=False))
# Retired moves can still appear in saved history. Include their approved
# stills without restoring them to the engine's choices (see 6463f15).
moves = public / 'media/moves'
manifest = moves / 'manifest.json'
pictures = json.loads(manifest.read_text())
for record in json.loads(Path('retired/manifest.json').read_text()):
    if not any(item['moveId'] == record['moveId'] for item in pictures):
        copy(Path('retired') / record['file'], moves)
        pictures.append(record)
manifest.write_text(json.dumps(pictures, ensure_ascii=False))
copytree(data / 'body', public / 'body', dirs_exist_ok=True)
copy(data / 'body/figure.source.json', public)
catalog = json.loads((data / 'catalog.json').read_text())
catalog['exercises'].extend(json.loads((program / 'lifts.json').read_text()))
(public / 'catalog.json').write_text(json.dumps(catalog, ensure_ascii=False))
copy(main / 'assets/licenses/Vazirmatn-OFL.txt', public)
copy(main / 'res/font/vazirmatn_variable.ttf', public)
copytree('icons', public, dirs_exist_ok=True)

def emit(name, value):
    (generated / (name + '.ts')).write_text(
        'export default ' + json.dumps(value, ensure_ascii=False, indent=2) + ' as const\n')

strings = {s.attrib['name']: s.text.replace(r'\n', '\n').replace(r"\'", "'")
           for s in xml.parse(main / 'res/values/strings.xml').findall('string')
           if not s.attrib['name'].startswith((
               'summary_reminder_', 'home_missed_', 'missed_day', 'onb_schedule_', 'settings_schedule_', 'day_',
               'food_', 'photo_', 'goal_', 'reminder', 'update_', 'streak_', 'settings_item_updates',
               'allergen_', 'week_', 'meal_', 'pause_', 'move_session_', 'indicator_', 'home_week_',
               'home_food_', 'home_goal_', 'home_photo_', 'summary_photo_', 'measure_', 'quick_weight_'))}
# The Android-only local-storage claim is replaced by the web privacy notice.
medical, separator, _ = strings.pop('onb_disclaimer_body').partition(' و اطلاعات سلامت')
if not separator:
    raise ValueError('Review disclaimer before publishing the web privacy notice')
strings['medical_disclaimer'] = medical + '.'
emit('strings', strings)
ops = dict(moveTo='M', lineTo='L', arcTo='A', curveTo='C', close='Z',
           horizontalLineTo='H', verticalLineTo='V')
icons = {}
for name, params, path in re.findall(r'icon\("(\w+)"\) \{\s+path\((.*?)\) \{(.*?)\n +\}',
                                    (theme / 'BadansaziIcons.kt').read_text(), re.S):
    parts = []
    for op, args in re.findall(r'(\w+)\((.*?)\)', path):
        values = ['1' if x == 'true' else '0' if x == 'false' else x.rstrip('f')
                  for x in args.split(', ')]
        parts.append(ops[op] + ' '.join(values))
    icons[name] = ''.join(parts)
emit('icons', icons)

manifest = dict(name=strings['app_name'], short_name=strings['app_name'], lang='fa', dir='rtl',
                start_url='/', display='standalone', theme_color='#0F1216', background_color='#EEF1F4',
                icons=[dict(src=f'/launcher-{size}.png', sizes=f'{size}x{size}', type='image/png',
                            purpose='any maskable') for size in (192, 512)])
(public / 'manifest.webmanifest').write_text(json.dumps(manifest, ensure_ascii=False))

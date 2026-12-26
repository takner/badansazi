"""Web-only movements. Reuse the gym rig, keep Android assets untouched."""
import json
import sys
from concurrent.futures import ThreadPoolExecutor

from build import ROOT, delivery, frames_for, encode, source_record, carry_review

folder = ROOT.parents[1] / 'web/program'
media = folder / 'media'


def pose(key):
    return json.loads((ROOT / 'poses' / (key + '.json')).read_text())


def seated(spec):
    bench = pose('seated_dumbbell_shoulder_press')
    spec['trunk'] = dict(pelvis=[0, .56, 0], pitch=[0, 0])
    spec['legs'] = bench['legs']
    spec['apparatus']['bench'] = bench['apparatus']['bench']


def poses():
    p = pose('incline_dumbbell_press')
    p['trunk'].update(roll=-90, pelvis=[0, .588, 0])
    p['legs']['feet'] = [[.105, .092, .462], [.105, .092, .462]]
    p['legs']['pole'] = [1, 0, .32]
    p['arms'] = dict(mode='fk', upper=[66, 138], lower=[72, 142], flare=[10, 12],
                     lowerFlare=[11, 11], left=dict(mode='fk', upper=[60, 60],
                     lower=[90, 90], flare=[-46, -46], lowerFlare=[-14, -14]))
    p['apparatus'].update(single=True, light=True)
    p['camera']['direction'] = [2.5, 1.19, .95]
    yield 'side_lying_lateral_raise', p

    p = pose('seated_dumbbell_reverse_wrist_curl')
    p['arms'].update(lowerFlare=[0, 0], wrist=[31, -29])
    del p['apparatus']['load']
    p['apparatus'].update(machine='ez', underhand=False)
    yield 'ez_wrist_extension', p

    p = pose('standing_cable_hip_abduction')
    p['apparatus'] = dict(kind='station', post=[-.615, .12, 1.41])
    p['trunk'].update(path=[[0, .912, 0], [-.021, .859, 0]])
    p['legs'] = dict(mode='feet', feet=[[.135, .104, 0], [.393, .092, 0]],
                     pole=[.18, 0, 1], left=p['legs']['left'])
    yield 'supported_toe_tap', p

    p = pose('goblet_squat')
    p['arms'] = dict(mode='reach', grip=[[.244, .535, 1.104], [.244, .535, 1.104]],
                     pole=[.72, .05, -1], space='world')
    p['trunk'] = dict(pelvis=[0, .655, .587], pitch=[47, 56], pivot=[0, .092, 0])
    p['legs'] = dict(mode='feet', feet=[[.155, .092, 0], [.155, .092, 0]],
                     pole=[.06, 0, 1], shoe=[34, 34])
    p['apparatus'] = dict(kind='station', bench=dict(
        pads=[[[0, .453, 1.14], [.94, .081, .35], 0]], posts=[[-.34, 1.14, .43], [.34, 1.14, .43]]))
    yield 'bench_push_up', p

    p = pose('goblet_squat')
    p['trunk']['path'][1] = [0, .636, -.168]
    p['apparatus'] = dict(kind='station', post=[0, .532, 1.43])
    p['arms'] = dict(mode='reach', grip=[[.048, 1.19, .532], [.048, 1.19, .532]],
                     pole=[.65, -.88, -.34], space='world', vertical=True)
    yield 'supported_squat', p

    p = pose('lat_pulldown')
    p['arms']['left'] = pose('cable_lateral_raise')['arms']['left']
    del p['apparatus']['load']
    p['apparatus'].update(single=True)
    p['apparatus']['cable'].update(single=True, outlet=[.31, 1.95, .15])
    yield 'single_lat_pulldown', p

    p = pose('seated_dumbbell_shoulder_press')
    del p['apparatus']['load']
    p['apparatus']['cable'] = dict(outlet=[0, .125, -.34], stack=[0, -.7], height=1.85, split=.77)
    yield 'seated_cable_shoulder_press', p

    p = pose('cable_lateral_raise')
    p['arms'] = dict(mode='reach', grip=[[.09, 1.395, .58], [.77, 1.395, .12]],
                     pole=[1, -.25, -.8], space='world', left=p['arms']['left'])
    p['apparatus']['cable'].update(outlet=[-.55, 1.4, .9], stack=[-.55, 1.2])
    p['camera']['direction'] = [1.25, .91, -2.15]
    yield 'single_reverse_cable_fly', p

    for y in (False, True):
        p = pose('cable_lateral_raise')
        del p['arms']['left']
        if y:
            p['arms'].update(upper=[8, 143], lower=[14, 151], flare=[10, 34], lowerFlare=[8, 36])
        p['apparatus'] = dict(kind='station', cable=dict(outlet=[0, .125, .49],
                               stack=[0, .86], height=1.62, split=.61, crossed=True))
        p['camera']['direction'] = [1.05, .5, -2.72] if y else [1.55, .64, 2]
        yield 'double_cable_y_raise' if y else 'double_cable_lateral_raise', p

    p = pose('incline_dumbbell_curl')
    del p['apparatus']['underhand']
    p['apparatus'].update(gripAxis='z', rotateBell=True)
    p['arms'].update(lowerFlare=[1, 0], lower=[18, 126])
    yield 'incline_hammer_curl', p

    p = pose('hammer_curl')
    p['apparatus'].update(single=True)
    p['arms'].update(upper=[4, 19], lower=[17, 129], flare=[9, -10], lowerFlare=[-4, -52],
                     left=pose('cable_lateral_raise')['arms']['left'])
    p['camera']['direction'] = [1.6, .55, 2.8]
    yield 'cross_hammer_curl', p

    p = pose('incline_bench_preacher_curl')
    del p['apparatus']['load']
    p['apparatus'].update(cable=dict(outlet=[.18, .125, 1.06], stack=[.18, 1.4], single=True, height=1.36))
    yield 'cable_preacher_curl', p

    p = pose('chest_supported_rear_delt_raise')
    p['arms'].update(upper=[5, 5], lower=[18, 121], flare=[13, 13], lowerFlare=[5, 5])
    p['apparatus'].update(gripAxis='x', underhand=True)
    p['camera']['direction'] = [1.6, .3, 2.69]
    yield 'spider_curl', p

    p = pose('dumbbell_lateral_raise')
    p['arms']['left'] = pose('standing_cable_hip_abduction')['arms']['left']
    p['apparatus'].update(single=True, post=[-.615, .12, 1.41])
    yield 'supported_lateral_raise', p

    p = pose('incline_dumbbell_fly')
    del p['apparatus']['load']
    p['arms'].update(spread=[72, 4], bend=22)
    p['apparatus'].update(cable=dict(outlet=[0, .18, -.78], stack=[0, -1.12], height=1.43, split=1.14))
    yield 'incline_cable_fly', p

    p = pose('goblet_squat')
    p['trunk']['path'][1] = [0, .628, -.192]
    p['arms'] = dict(mode='fk', upper=[75, 85], lower=[82, 92], flare=[2, 2], lowerFlare=[0, 0])
    p['apparatus'] = dict(kind='station', bench=dict(
        pads=[[[0, .494, -.32], [.55, .082, .52], 0]], posts=[[0, -.53, .47], [0, -.11, .47]]))
    yield 'high_bench_stand', p

    p = pose('seated_calf_raise')
    seated(p)
    p['legs']['left'] = dict(p['legs'])
    p['legs'].update(toePivot=True, shoe=[0, 26])
    p['apparatus'] = dict(kind='station', load='bells', single=True, light=True, bench=p['apparatus']['bench'])
    p['arms'].update(grip=[[.14, .675, .353], [.14, .728, .353]],
                     left=pose('cable_lateral_raise')['arms']['left'])
    yield 'single_seated_calf_raise', p

    p = pose('seated_dumbbell_shoulder_press')
    del p['apparatus']['load']
    p['legs'] = dict(mode='fk', thigh=[87, 87], shin=[6, 79], shoe=[0, -67], left=p['legs'])
    p['arms'] = dict(mode='fk', upper=[8, 8], lower=[29, 29], flare=[9, 9], lowerFlare=[0, 0])
    p['apparatus'].update(cable=dict(outlet=[.16, .14, -.54], stack=[.16, -.85], height=1.45, cuff='ankle'))
    yield 'seated_cable_leg_extension', p

    p = pose('dumbbell_lateral_raise')
    seated(p)
    p['arms'].update(flare=[18, 78], lowerFlare=[19, 70])
    yield 'seated_dumbbell_lateral_raise', p

    p = pose('hammer_curl')
    seated(p)
    p['arms'].update(flare=[20, 17], lowerFlare=[6, 1])
    yield 'seated_hammer_curl', p

    p = pose('cable_curl')
    p['apparatus'] = pose('rope_triceps_pushdown')['apparatus']
    p['apparatus']['cable'].update(outlet=[0, .14, .74])
    p['arms'].update(flare=[9, 11], lowerFlare=[-11, -6], lower=[23, 124])
    p['camera']['direction'] = [1.65, .58, 1.39]
    yield 'rope_hammer_curl', p

    p = pose('standing_cable_hip_abduction')
    p['apparatus'] = dict(kind='station', post=[-.615, .12, 1.41])
    p['legs'].update(flare=[5, 31], lowerFlare=[5, 30])
    yield 'supported_hip_abduction', p

    p = pose('supported_dumbbell_calf_raise')
    del p['apparatus']['load']
    yield 'supported_calf_raise', p

    p = pose('supported_dumbbell_calf_raise')
    del p['arms']['left'], p['apparatus']['single'], p['apparatus']['post']
    yield 'double_dumbbell_calf_raise', p

    p = pose('seated_calf_raise')
    seated(p)
    p['apparatus'] = dict(kind='station', load='bells', light=True,
                          bench=p['apparatus']['bench'])
    p['legs'].update(toePivot=True, shoe=[0, 26])
    p['arms']['grip'] = [[.14, .675, .353], [.14, .728, .353]]
    yield 'seated_dumbbell_calf_raise', p

    p = pose('pallof_press')
    seated(p)
    p['arms']['grip'] = [[.026, .961, .2], [.026, .961, .585]]
    p['apparatus']['cable']['outlet'][1] = .961
    yield 'seated_pallof_press', p

    p = pose('cable_glute_kickback')
    p['legs'].update(thigh=[5, 5], shin=[-14, -98], shoe=[5, 85])
    p['camera']['direction'] = [2.4, .56, -.78]
    yield 'standing_cable_leg_curl', p

    p = pose('seated_dumbbell_reverse_wrist_curl')
    p['arms']['lowerFlare'] = [0, 0]
    p['apparatus'].update(load='handle', half=.26, cable=dict(outlet=[0, .11, .89],
                                                              height=1.4, stack=[0, 1.16]))
    p['camera']['direction'] = [2.4, 1.02, .53]
    yield 'cable_wrist_extension', p

    p = pose('cable_lateral_raise')
    p['arms'].update(upper=[8, 143], lower=[14, 151], flare=[10, 34], lowerFlare=[8, 36])
    p['apparatus']['cable'].update(outlet=[-.4, .13, .48], stack=[-.69, .48])
    p['camera']['direction'] = [1.02, .4, -2.8]
    p['unilateral'] = True
    yield 'cable_y_raise', p

    p = pose('cable_lateral_raise')
    p['arms'] = dict(mode='reach', grip=[[.09, 1.395, .58], [.77, 1.395, .12]],
                     pole=[1, -.25, -.8], space='world')
    p['apparatus'] = dict(kind='station', cable=dict(outlet=[0, 1.4, .93],
                          height=1.95, stack=[0, 1.15], split=.86, crossed=True))
    p['camera']['direction'] = [-.9, 1.28, -2.3]
    yield 'cable_reverse_fly', p

    for incline in (True, False):
        p = pose('incline_dumbbell_press' if incline else 'seated_dumbbell_shoulder_press')
        if not incline:
            p['arms'].update(grip=[[.4, .946, .135], [.162, 1.05, .539]],
                             pole=[.8, -.6, -.65])
        p['apparatus'].pop('load')
        p['apparatus']['cable'] = dict(outlet=[0, .19 if incline else .91, -.91],
                                       stack=[0, -1.2], height=1.6, split=1.05)
        yield 'incline_cable_press' if incline else 'seated_cable_chest_press', p

    p = pose('supported_dumbbell_calf_raise')
    del p['trunk']['path'], p['arms']['left'], p['apparatus']['post']
    p['trunk']['pelvis'][1] = .907
    p['legs'] = dict(mode='feet', feet=[[.118, .092, -.13], [.118, .092, .13]],
                     pole=[.04, 0, 1], stride=.081)
    p['camera']['direction'] = [1.8, .55, 2.64]
    p['durationMs'] = 1960
    p['poster'] = .55
    yield 'suitcase_carry', json.loads(json.dumps(p))

    p['legs'].update(feet=[[.129, .092, -.018], [.129, .092, .018]], stride=.172)
    p['poster'] = .25
    p['camera']['direction'] = [2.4, .67, 1.53]
    yield 'suitcase_march', json.loads(json.dumps(p))

    # A static hold: show the hand settling the bell at the hip without a side bend.
    p['legs'].pop('stride')
    p['trunk']['pitch'] = [2, 0]
    p['arms'].update(flare=[26, 15], lowerFlare=[12, 6], lower=[16, 5],
                     left=pose('cable_lateral_raise')['arms']['left'])
    p['durationMs'] = 3400
    p['poster'] = .5
    p['camera']['direction'] = [1.19, .46, 2.5]
    yield 'suitcase_hold', p


def render(item):
    key, spec = item
    if len(sys.argv) > 1 and key not in sys.argv[1:]:
        return
    print(key, flush=True)
    spec.update(id=key, targets=targets[key])
    count = delivery(spec)
    encode(frames_for(spec, count), spec, media)


if __name__ == '__main__':
    lifts = json.loads((folder / 'lifts.json').read_text())
    # Highlight the specific part worked, even when the ledger groups it more broadly.
    targets = {e['id']: [e['muscle'], *e['helpers']] for e in lifts}
    for lift in lifts:
        if 'LOWER_TRAPS' in lift['parts']:
            targets[lift['id']][0] = 'LOWER_TRAPS'
    targets['spider_curl'] = ['BICEPS']
    assert set(targets) == {key for key, _ in poses()}
    with ThreadPoolExecutor(max_workers=2) as pool:
        list(pool.map(render, poses()))
    records = [source_record(dict(id=key), media / (key + '.webp')) for key in targets]
    manifest = media / 'manifest.json'
    previous = {r['file']: r for r in json.loads(manifest.read_text())} if manifest.exists() else {}
    for record in records:
        carry_review(record, previous.get(record['file'], {}))
    manifest.write_text(json.dumps(records, ensure_ascii=False, indent=2) + '\n')

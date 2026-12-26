"""Web-only movements. Reuse the gym rig, keep Android assets untouched."""
import json
import sys
from concurrent.futures import ThreadPoolExecutor

from build import ROOT, delivery, frames_for, encode, source_record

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
    yield 'cable_wrist_extension', p

    p = pose('cable_lateral_raise')
    p['arms'].update(upper=[8, 143], lower=[14, 151], flare=[10, 34], lowerFlare=[8, 36])
    p['apparatus']['cable'].update(outlet=[-.4, .13, .48], stack=[-.69, .48])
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
    yield 'suitcase_carry', p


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
    targets = {e['id']: [e['muscle'], *e['helpers']] for e in lifts}
    assert set(targets) == {key for key, _ in poses()}
    with ThreadPoolExecutor(max_workers=2) as pool:
        list(pool.map(render, poses()))
    records = [source_record(dict(id=key), media / (key + '.webp')) for key in targets]
    (media / 'manifest.json').write_text(json.dumps(records, ensure_ascii=False, indent=2) + '\n')

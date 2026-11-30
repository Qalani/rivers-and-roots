#!/usr/bin/env python3
"""Articulate the existing skiff operator; keep all palette pixels unchanged."""
import copy
import fishery_module_assets as modules
import sustainable_fishery_assets as base

def shifted(parts, pivot):
    result = copy.deepcopy(parts)
    for part in result:
        for key in ('from', 'to'):
            part[key] = [part[key][i] - pivot[i] for i in range(3)]
    return result

def main():
    base.TEXTURES.update({
        'wood':'riversandroots:block/fishery_weathered_timber',
        'dark':'riversandroots:block/fishery_wet_timber',
        'binding':'riversandroots:block/fishery_rope',
        'copper':'riversandroots:block/fishery_aged_copper',
        'patina':'riversandroots:block/fishery_patinated_copper',
        'particle':'riversandroots:block/fishery_weathered_timber',
    })
    pieces = base.skiff()
    head_names = {'copper_engine_head', 'little_glowing_eye', 'reed_hat', 'hat_crown'}
    body = [p for p in pieces if p['name'] == 'engine_body']
    head = [p for p in pieces if p['name'] in head_names]
    hull = [p for p in pieces if p['name'] not in head_names | {'engine_body'}]
    for p in hull:
        if p['name'] == 'catch_tray': p['from'][0],p['to'][0] = 3.7,12.3
    # The articulated neck has a tiny clearance, so opposing joint caps cannot z-fight.
    body[0]['to'][1] -= .025
    for p in head:
        if p['name'] == 'copper_engine_head': p['from'][1] += .025
    hull.append(base.box('stern_crossbeam',[4,2.8,12.7],[12,3.5,14],'wood'))
    hull.append(base.box('stern_mooring_cleat',[7.2,3.5,13.1],[8.8,4.3,14.1],'copper'))
    models = {
        'fishery_skiff': hull,
        'fishery_crew_body': shifted(body,[8,3.5,8.5]),
        'fishery_crew_head': shifted(head,[8,7.5,8.5]),
        'fishery_crew_brow': [base.box('lowered_copper_brow',[-.60,-.16,-.10],[.60,.16,.10],'copper')],
    }
    for name, elements in models.items(): base.export(name, modules.shell(elements))
    base.write(base.ART/'crew_provenance.json',{
        'release':'1.19.0','models':list(models),'new_texture_pixels':False,
        'method':'Existing operator split into articulated body and head; shared solid-union clipping for each moving part',
        'crew_base_model_pixels':[8,3.5,8.5],'head_pivot_relative_pixels':[0,4,0],
        'cargo_positions_world_blocks':[[-.09,.17,-.15],[.09,.17,-.15]],
        'animations':['backward tumble and hands on hips','sideways topple and straighten hat',
                      'forward stumble and dust apron','opposite tumble and indignant shrug']})

if __name__ == '__main__': main()

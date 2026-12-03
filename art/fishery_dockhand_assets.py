#!/usr/bin/env python3
"""Articulated miniature dock worker, sharing the skiffs' existing timber/copper/thatch sprites."""
import fishery_module_assets as modules
import sustainable_fishery_assets as base
import copy


def main():
    # Match the release palette without rewriting the textures or existing fishery meshes.
    base.TEXTURES.update({
        'wood': 'riversandroots:block/fishery_weathered_timber',
        'dark': 'riversandroots:block/fishery_wet_timber',
        'binding': 'riversandroots:block/fishery_rope',
        'copper': 'riversandroots:block/fishery_aged_copper',
        'patina': 'riversandroots:block/fishery_patinated_copper',
        'particle': 'riversandroots:block/fishery_weathered_timber',
    })
    box = base.box
    models = {
        'fishery_dockhand_body': [
            box('patinated_coat', [-2.5, 4, -2.5], [2.5, 8, 2.5], 'patina'),
            box('copper_head', [-3, 8, -3], [3, 11, 2], 'copper'),
            box('little_glowing_eye', [-1, 8.9, -3.3], [1, 10.2, -3], 'glow'),
            box('reed_hat', [-4, 11, -4], [4, 12.3, 3], 'reed'),
            box('hat_crown', [-2, 12.3, -2], [2, 13.1, 1], 'binding'),
            box('woven_apron', [-2, 4.1, -2.7], [2, 6.7, -2.5], 'binding'),
        ],
        'fishery_dockhand_arm': [
            box('wooden_forearm', [-.7, -3.2, -.7], [.7, 0, .7], 'wood'),
            box('copper_hand', [-.9, -4, -.9], [.9, -3.2, .9], 'copper'),
        ],
        'fishery_dockhand_leg': [
            box('wooden_leg', [-.75, -3.2, -.75], [.75, 0, .75], 'wood'),
            box('dark_boot', [-1, -4, -1.25], [1, -3.2, 1], 'dark'),
        ],
        # Idle gestures. The single-segment arms cannot bend, so folded arms are their own part, built
        # hanging from the shoulder line and swung forward by the renderer to the arms' approach angle.
        'fishery_dockhand_folded_arms': [
            box('folded_upper_arm_right', [2.65, -3.5, -.7], [4.05, 0, .7], 'wood'),
            box('folded_upper_arm_left', [-4.05, -3.5, -.7], [-2.65, 0, .7], 'wood'),
            # The right forearm crosses in front and above the left one; each hand tucks by the other elbow.
            box('front_forearm', [-2.65, -3.65, -2.25], [2.65, -2.45, -1.05], 'wood'),
            box('back_forearm', [-2.65, -4.35, -1.45], [2.65, -3.15, -.25], 'wood'),
            box('tucked_hand_right', [-3.25, -3.75, -2.4], [-1.85, -2.35, -1.0], 'copper'),
            box('tucked_hand_left', [1.85, -4.45, -1.6], [3.25, -3.05, -.2], 'copper'),
        ],
        # A copper lid hinged at the top of the glowing eye, scaled down over it for blinks, yawns and dozing.
        'fishery_dockhand_eyelid': [
            box('copper_eyelid', [-1.05, -1.35, -.12], [1.05, 0, 0], 'copper'),
        ],
    }
    # The same head and hat now turn independently for greetings and conversations.
    head_names = {'copper_head', 'little_glowing_eye', 'reed_hat', 'hat_crown'}
    original = models['fishery_dockhand_body']
    models['fishery_dockhand_body'] = [p for p in original if p['name'] not in head_names]
    models['fishery_dockhand_head'] = copy.deepcopy([p for p in original if p['name'] in head_names])
    for part in models['fishery_dockhand_body']:
        if part['name'] == 'patinated_coat': part['to'][1] -= .025
    for part in models['fishery_dockhand_head']:
        for key in ('from', 'to'): part[key][1] -= 8
        if part['name'] == 'copper_head': part['from'][1] += .025
    for name, pieces in models.items():
        base.export(name, modules.shell(pieces))
    base.write(base.ART / 'dockhand_provenance.json', {
        'release': '1.20.0',
        'native_models': list(models),
        'method': 'Original articulated cuboids and independent head using the existing skiff palette; solid-union face clipping',
        'scale': .60,
        'height_model_pixels': 13.1,
        'shared_materials': True,
        'new_texture_pixels': False,
        'idle_gesture_parts': ['fishery_dockhand_folded_arms', 'fishery_dockhand_eyelid'],
    })


if __name__ == '__main__':
    main()

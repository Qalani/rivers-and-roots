#!/usr/bin/env python3
"""Package the validated 1.29 transport routes release and its exact executed evidence.

This script never builds or runs tests. It refuses incomplete/stale evidence,
existing output targets, or a production JAR different from the compatibility
run. The complete 1.28 package is a read-only baseline throughout.
"""
from pathlib import Path
from datetime import datetime, timezone
import hashlib
import json
import re
import shutil
from fnmatch import fnmatchcase
import xml.etree.ElementTree as ET
import zipfile


ROOT = Path(__file__).resolve().parent.parent
PROJECT = ROOT / 'work/rivers-and-roots'
BASELINE = ROOT / 'baseline/Rivers-and-Roots-1.28.0-Fabric-1.21.1'
EVIDENCE = ROOT / 'tooling/transport-1290'
COMPAT = ROOT / 'tooling/compatibility-1290'
OUT = ROOT / 'output'
VERSION = '1.29.0'
LANDING_RESOURCE = 'assets/riversandroots/models/block/delivery_landing.json'
NAME = f'Rivers-and-Roots-{VERSION}-Fabric-1.21.1'
COPY_EXCLUDES = ('build', '.gradle', 'run', '.git', '__pycache__', '*.pyc',
                 'logs', 'crash-reports', 'server.properties')


def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def require(ok, message):
    if not ok:
        raise RuntimeError(message)


def load(path):
    return json.loads(Path(path).read_text())


def copy(path, target):
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(path, target)


def cases(path):
    return [
        {'name': case.attrib.get('name'), 'class': case.attrib.get('classname'),
         'failure': case.find('failure') is not None,
         'error': case.find('error') is not None,
         'skipped': case.find('skipped') is not None}
        for case in ET.parse(path).getroot().iter('testcase')
    ]


def counts(rows):
    return {'tests': len(rows), **{
        key: sum(bool(row[key]) for row in rows)
        for key in ('failure', 'error', 'skipped')
    }}


def passed(rows):
    return bool(rows) and not any(
        row[key] for row in rows for key in ('failure', 'error', 'skipped'))


def methods(source, annotation):
    # All current suites use ordinary annotated void methods. If that changes,
    # fail explicitly instead of silently weakening the complete-suite check.
    text = re.sub(r'/\*.*?\*/|//[^\n]*', '', source.read_text(), flags=re.S)
    count = len(re.findall(r'@' + annotation + r'\b', text))
    names = re.findall(r'@' + annotation + r'\b[\s\S]*?\bvoid\s+(\w+)\s*\(', text)
    require(len(names) == count, f'Unrecognized {annotation} declaration in {source}')
    require(len(names) == len(set(names)), f'Duplicate test method in {source}')
    return names


def game_declarations(classes, project=PROJECT):
    require(len(classes) == len(set(classes)), 'Duplicate registered GameTest class')
    declarations = {}
    for name in classes:
        source = project / 'src/gametest/java' / Path(name.replace('.', '/')).with_suffix('.java')
        declarations[name] = {
            'source_sha256': sha(source),
            'methods': methods(source, 'GameTest'),
        }
    return declarations


def game_names(declarations):
    return {
        f'{name.rsplit(".", 1)[-1]}.{method}'.lower()
        for name, entry in declarations.items() for method in entry['methods']
    }


def check_game_coverage(rows, declarations, label):
    expected = game_names(declarations)
    actual = [row['name'].lower() for row in rows]
    require(passed(rows), f'{label} must have no failing, skipped or errored cases')
    require(len(actual) == len(set(actual)), f'{label} contains duplicate cases')
    require(set(actual) == expected,
            f'{label} is incomplete or stale: missing={sorted(expected-set(actual))}, '
            f'unexpected={sorted(set(actual)-expected)}')


def file_manifest(directory):
    return {str(path.relative_to(directory)): sha(path)
            for path in sorted(directory.rglob('*')) if path.is_file()}


def manifest_digest(manifest):
    return hashlib.sha256(json.dumps(manifest, sort_keys=True, separators=(',', ':')).encode()).hexdigest()


def included_source(path):
    return not any(fnmatchcase(part, pattern)
                   for part in path.relative_to(PROJECT).parts for pattern in COPY_EXCLUDES)



def verify_resource_group(current, previous, label, predicate):
    current_paths = sorted(name for name in current.namelist() if predicate(name) and not name.endswith('/'))
    previous_paths = sorted(name for name in previous.namelist() if predicate(name) and not name.endswith('/'))
    require(current_paths and current_paths == previous_paths,
            f'The {label} resource set must match the immutable 1.28 release')
    checks = []
    for name in current_paths:
        raw = current.read(name)
        require(raw == previous.read(name), f'An unchanged {label} resource was modified: {name}')
        require(raw == (PROJECT / 'src/main/resources' / name).read_bytes(), f'Stale packaged {label} resource: {name}')
        require(raw == (BASELINE / 'source/rivers-and-roots/src/main/resources' / name).read_bytes(),
                f'Baseline source/JAR mismatch for {label}: {name}')
        checks.append({'path': name, 'sha256': hashlib.sha256(raw).hexdigest()})
    return checks


def reported_source(name):
    return name.split('/')[0] in ('src', 'licenses', 'docs', 'art') or name in (
        'README.md', 'CHANGELOG.md', 'VALIDATION.md', 'LICENSE', 'THIRD_PARTY_NOTICES.txt',
        'AUDIO_CREDITS.txt', 'AUDIO_SOURCES.json', 'build.gradle', 'settings.gradle',
        'gradle.properties', 'gradlew', 'gradlew.bat')


def source_delta(current):
    previous = {name: digest for name, digest in file_manifest(BASELINE / 'source/rivers-and-roots').items()
                if reported_source(name)}
    return {
        'baseline_release': '1.28.0',
        'added': [{'path': name, 'sha256': current[name]} for name in sorted(current.keys() - previous.keys())],
        'modified': [{'path': name, 'before_sha256': previous[name], 'after_sha256': current[name]}
                     for name in sorted(current.keys() & previous.keys()) if current[name] != previous[name]],
        'removed': [{'path': name, 'sha256': previous[name]} for name in sorted(previous.keys() - current.keys())],
    }


def declared_unit_names(project):
    return {(str(path.relative_to(project / 'src/test/java').with_suffix('')).replace('/', '.'), method)
            for path in (project / 'src/test/java').rglob('*.java') for method in methods(path, 'Test')}


def baseline_snapshot():
    return {
        'mod_sha256': sha(BASELINE / 'mods/rivers-and-roots-1.28.0.jar'),
        'source_tree_sha256': manifest_digest(file_manifest(BASELINE / 'source/rivers-and-roots')),
        'package_manifest_sha256': sha(BASELINE / 'SHA256SUMS.json'),
    }


def main():
    mod = PROJECT / f'build/libs/rivers-and-roots-{VERSION}.jar'
    package = OUT / NAME
    report = OUT / f'Rivers-and-Roots-{VERSION}-Validation.json'
    archive = OUT / (NAME + '.zip')
    artifact_index = OUT / 'release-artifacts-1290.json'
    targets = (package, OUT / mod.name, report, archive, artifact_index)
    for target in targets:
        require(not target.exists(), f'Inspect existing output before replacing it: {target}')
        require(target.resolve() != BASELINE.resolve() and BASELINE.resolve() not in target.resolve().parents,
                'An output target must never replace the immutable 1.28 baseline')
    require((BASELINE / 'source/rivers-and-roots/src').is_dir(), 'The complete immutable 1.28 source baseline is required')
    baseline_before = baseline_snapshot()

    compat = load(COMPAT / 'production-compatibility.json')
    test_classes = load(PROJECT / 'src/gametest/resources/fabric.mod.json')['entrypoints']['fabric-gametest']
    declarations = game_declarations(test_classes)
    new_test_classes = {
        str(path.relative_to(PROJECT / 'src/gametest/java').with_suffix('')).replace('/', '.')
        for path in (PROJECT / 'src/gametest/java').rglob('*.java')
        if re.search(r'@GameTest\s*\(', path.read_text())
        and not (BASELINE / 'source/rivers-and-roots' / path.relative_to(PROJECT)).exists()
    }
    require(bool(new_test_classes) and new_test_classes <= set(declarations),
            'Every new routing, capacity and round-trip regression suite must be registered and executed')
    require({'dev.riversandroots.fishery.TransportRoutePlanningGameTests',
             'dev.riversandroots.fishery.DeliveryLandingManagementGameTests'} <= set(declarations),
            'Existing route-planning and landing-management suites must remain registered and executed')
    game_file = EVIDENCE / 'final-gametest-results.xml'
    games = cases(game_file)
    check_game_coverage(games, declarations, 'The complete final GameTest suite')

    unit_files = sorted((PROJECT / 'build/test-results/test').glob('TEST-*.xml'))
    units = [case for path in unit_files for case in cases(path)]
    expected_units = declared_unit_names(PROJECT)
    actual_units = [(case['class'], re.sub(r'\(\)$', '', case['name'])) for case in units]
    require(passed(units) and len(actual_units) == len(set(actual_units))
            and set(actual_units) == expected_units, 'The complete current JUnit suite must pass without duplicates or omissions')
    build_log = EVIDENCE / 'final-build.log'
    require('BUILD SUCCESSFUL' in build_log.read_text(), 'The final build must succeed')
    require(all(path.stat().st_mtime_ns <= build_log.stat().st_mtime_ns
                for path in (PROJECT / 'src').rglob('*') if path.is_file()),
            'Source files changed after the final build; rebuild and repeat the affected validation')
    require(VERSION in (PROJECT / 'VALIDATION.md').read_text().splitlines()[0], 'Current 1.29 validation notes are required')
    require((PROJECT / 'docs/UPDATING_TO_1.29.0.txt').is_file(), 'Current upgrade instructions are required')

    require(compat['release'] == VERSION and compat['passed']
            and all(compat['checks'].values()) and compat['mod_sha256'] == sha(mod),
            'Production compatibility must pass with this exact 1.29 JAR')
    compatibility_xml = Path(compat['junit_xml'])
    compatibility_log = Path(compat['log'])
    require(compat['junit_xml_sha256'] == sha(compatibility_xml), 'The executed production XML has changed')
    require(compat['log_sha256'] == sha(compatibility_log), 'The executed production log has changed')
    selected_classes = load(COMPAT / 'selected-tests.json')
    selected_declarations = game_declarations(selected_classes)
    require(new_test_classes <= set(selected_declarations),
            'Production compatibility must exercise every newly added gameplay suite')
    production_cases = cases(compatibility_xml)
    check_game_coverage(production_cases, selected_declarations, 'The exact production compatibility suite')
    require(len(production_cases) == compat['test_count'] == compat['test_counts']['expected'],
            'Production compatibility totals must match the current declared selection')
    recorded_sources = {entry['class']: entry for entry in compat['selected_test_sources']}
    require(set(recorded_sources) == set(selected_declarations), 'Production selection differs from its recorded test sources')
    for name, entry in selected_declarations.items():
        recorded = recorded_sources[name]
        require(recorded['source_sha256'] == entry['source_sha256']
                and recorded['expected_tests'] == len(entry['methods']),
                f'Production test source changed after execution: {name}')
    addon = COMPAT / 'production-gametest-jars' / f'rivers-and-roots-{VERSION}-testmod.jar'
    require(sha(addon) == compat['test_addon_sha256'], 'The production test addon differs from the tested bytes')

    # This release changes behaviour and GUI route strokes, not model/raster/audio resources.
    # Retained native asset audits must still describe the exact packaged bytes.
    audit_path = PROJECT / 'art/transport_network/resource-audit.json'
    model_audit = load(audit_path)
    require(audit_path.read_bytes() == (BASELINE / 'source/rivers-and-roots/art/transport_network/resource-audit.json').read_bytes(),
            'The retained native-model audit must match its 1.28 evidence')
    require(all(entry['explicit_uvs_valid'] and entry['materials_resolve'] for entry in model_audit.values()),
            'The retained native model audit contains a failure')
    for name, entry in model_audit.items():
        require(sha(PROJECT / name) == entry['sha256'], 'Native model changed since the retained audit: ' + name)
    landing_audit_path = PROJECT / 'art/landing_orientation/resource-audit.json'
    landing_audit = load(landing_audit_path)
    require(landing_audit['release'] == '1.28.0' and landing_audit['model'] == 'src/main/resources/' + LANDING_RESOURCE,
            'The retained 1.28 audit of the exact directional landing model is required')
    require(all(landing_audit[key] for key in ('explicit_uvs_valid', 'materials_resolve',
                'native_generator_matches', 'deck_collision_unchanged'))
            and landing_audit['overlapping_coplanar_faces'] == 0,
            'The retained landing audit must pass geometry, UV, texture-reference and collision checks')
    require(landing_audit['sha256'] == sha(PROJECT / 'src/main/resources' / LANDING_RESOURCE),
            'The landing resource changed after its native audit')

    baseline_mod = BASELINE / 'mods/rivers-and-roots-1.28.0.jar'
    with zipfile.ZipFile(mod) as current, zipfile.ZipFile(baseline_mod) as previous:
        require(current.testzip() is None, 'The release JAR failed its ZIP integrity check')
        names = current.namelist()
        require(len(names) == len(set(names)), 'The release JAR has ambiguous duplicate entries')
        require(json.loads(current.read('fabric.mod.json'))['version'] == VERSION, 'Wrong packaged version')
        model_checks = verify_resource_group(current, previous, 'model', lambda name: name.startswith('assets/') and '/models/' in name )
        landing_bytes = current.read(LANDING_RESOURCE)
        require(landing_bytes == (PROJECT / 'src/main/resources' / LANDING_RESOURCE).read_bytes()
                and hashlib.sha256(landing_bytes).hexdigest() == landing_audit['sha256'],
                'The packaged directional landing differs from its current audited source')
        require(previous.read(LANDING_RESOURCE) == landing_bytes,
                'The directional landing resource must retain its audited 1.28 appearance')
        changed_models = []
        blockstate_checks = verify_resource_group(current, previous, 'blockstate', lambda name: name.startswith('assets/') and '/blockstates/' in name)
        texture_checks = verify_resource_group(current, previous, 'texture', lambda name: name.startswith('assets/') and '/textures/' in name)
        recipe_checks = verify_resource_group(current, previous, 'recipe', lambda name: name.startswith('data/') and '/recipe/' in name)
        audio_checks = verify_resource_group(current, previous, 'audio clip', lambda name: name.endswith('.ogg'))
        sound_checks = verify_resource_group(current, previous, 'sound definition', lambda name: name.startswith('assets/') and name.endswith('/sounds.json'))
        sound_events = sum(len(json.loads(current.read(check['path']))) for check in sound_checks)
        json_count = 0
        for name in names:
            if name.endswith('.json'):
                json.loads(current.read(name))
                json_count += 1
        for name in ('AUDIO_CREDITS.txt', 'AUDIO_SOURCES.json', 'licenses/audio/CC-BY-4.0.txt', 'licenses/audio/CC0-1.0.txt'):
            require(current.read(name) == (PROJECT / name).read_bytes(), 'Attribution mismatch: ' + name)
            require(current.read(name) == previous.read(name), 'Unchanged attribution differs from 1.28: ' + name)
        removed_recipe = 'data/riversandroots/recipe/river_waybill.json'
        require(removed_recipe not in names and not (PROJECT / 'src/main/resources' / removed_recipe).exists(),
                'The obsolete River Waybill must not remain craftable')
        for name, entry in model_audit.items():
            resource = str(Path(name).relative_to('src/main/resources'))
            require(hashlib.sha256(current.read(resource)).hexdigest() == entry['sha256'],
                    'The packaged model differs from its retained audited source: ' + resource)
        require(not any('LoomHostSockets' in name for name in names), 'The host-only build adapter must never ship in the mod')

    focused_file = EVIDENCE / 'focused-final.xml'
    focused_cases = cases(focused_file)
    require(passed(focused_cases), 'The final focused regression run must pass')
    focused_classes = {name: entry for name, entry in declarations.items()
                       if any(case['name'].lower().startswith(name.rsplit('.', 1)[-1].lower() + '.')
                              for case in focused_cases)}
    check_game_coverage(focused_cases, focused_classes, 'The final focused regression run')
    require(new_test_classes <= set(focused_classes), 'The focused run must exercise every newly added gameplay suite')
    require({'dev.riversandroots.fishery.TransportHubGameTests',
             'dev.riversandroots.fishery.TransportSkiffGameTests',
             'dev.riversandroots.fishery.DeliveryLandingUpgradeGameTests',
             'dev.riversandroots.fishery.TransportRoutePlanningGameTests',
             'dev.riversandroots.fishery.DeliveryLandingManagementGameTests'} <= set(focused_classes),
            'The final focused run must cover the hub, routes, landing management, transport hull and landing-upgrade regression suites')
    evidence_files = sorted(path for path in EVIDENCE.iterdir()
                            if path.is_file() and path.suffix in ('.log', '.xml', '.json', '.png'))
    runs = [{'file': path.name, **counts(cases(path)), 'sha256': sha(path)}
            for path in evidence_files if path.suffix == '.xml']
    source_hashes = {
        str(path.relative_to(PROJECT)): sha(path)
        for tree in ('src', 'licenses', 'docs', 'art')
        for path in sorted((PROJECT / tree).rglob('*')) if path.is_file() and included_source(path)
    }
    for name in ('README.md', 'CHANGELOG.md', 'VALIDATION.md', 'LICENSE', 'THIRD_PARTY_NOTICES.txt',
                 'AUDIO_CREDITS.txt', 'AUDIO_SOURCES.json', 'build.gradle', 'settings.gradle',
                 'gradle.properties', 'gradlew', 'gradlew.bat'):
        path = PROJECT / name
        if path.is_file():
            source_hashes[name] = sha(path)
    baseline_project = BASELINE / 'source/rivers-and-roots'
    baseline_test_classes = load(baseline_project / 'src/gametest/resources/fabric.mod.json')['entrypoints']['fabric-gametest']
    previous_games = game_names(game_declarations(baseline_test_classes, baseline_project))
    new_unit_cases = sorted(expected_units - declared_unit_names(baseline_project))
    new_game_cases = sorted(game_names(declarations) - previous_games)
    changes = source_delta(source_hashes)
    validation = {
        'release': VERSION, 'minecraft': '1.21.1', 'generated_utc': datetime.now(timezone.utc).isoformat(),
        'passed': True, 'mod_sha256': sha(mod), 'mod_bytes': mod.stat().st_size,
        'unit_tests': {**counts(units), 'suites': len(unit_files), 'complete_declared_coverage': True,
                       'cases': units, 'xml_sha256': {path.name: sha(path) for path in unit_files}},
        'full_gametests': {**counts(games), 'registered_classes': len(test_classes),
                           'complete_declared_coverage': True, 'cases': games,
                           'declarations': declarations, 'xml_sha256': sha(game_file)},
        'focused_final': {**counts(focused_cases), 'xml_sha256': sha(focused_file)},
        'recorded_runs': runs,
        'build_log_sha256': sha(build_log),
        'production_compatibility': compat,
        'resources': {'baseline_release': '1.28.0', 'packaged_json_files_parsed': json_count,
                      'new_recipes': 0, 'new_models': 0, 'models_unchanged': model_checks,
                      'modified_models': changed_models, 'landing_orientation_audit': landing_audit,
                      'landing_orientation_audit_sha256': sha(landing_audit_path),
                      'landing_orientation_preview': 'validation-evidence/landing-orientation-preview-1280.png',
                      'blockstates_unchanged': blockstate_checks, 'textures_unchanged': texture_checks,
                      'recipes_unchanged': recipe_checks, 'river_waybill_recipe_absent': True,
                      'retained_model_audit': model_audit, 'retained_model_audit_sha256': sha(audit_path),
                      'retained_geometry_preview': 'validation-evidence/model-geometry-preview-1260.png',
                      'preview_limit': 'Retained 1.26 transport geometry and 1.28 landing projection; neither is an in-game screenshot or a new 1.29 visual run.'},
        'audio_preservation': {'unchanged_custom_clips': len(audio_checks), 'unchanged_events': sound_events,
                               'baseline_release': '1.28.0', 'checks': audio_checks, 'sound_definitions': sound_checks,
                               'new_native_audio_playback_run': False,
                               'note': 'All packaged clips and sound-event definitions exactly match 1.28. No new listening run is claimed.'},
        'changes_from_baseline': changes,
        'new_regressions_from_baseline': {'unit': [{'class': name, 'method': method} for name, method in new_unit_cases],
                                          'game': new_game_cases},
        'baseline_integrity': {'release': '1.28.0', **baseline_before, 'preserved_unchanged': True},
        'evidence_sha256': {path.name: sha(path) for path in evidence_files},
        'source_sha256': source_hashes,
        'limits': [
            'Headless Minecraft server tests and compiled client code; no graphical playtest in the user\'s world.',
            'No new FPS/TPS benchmark or percentage performance improvement is claimed.',
            'Direct route searches begin independently of the ecological survey, progress within bounded work and use suitable water at one level; installed home-landing range and ordinary loaded chunks still apply. No chunk tickets or forced loads are supplied.',
            'The running world retains at most eight shared endpoint-network caches. Reopening can reuse them, but eviction, a world restart or relevant terrain/endpoint changes can require another search.',
            'Repeated physical handovers can use the whole unlocked hold, subject to a finite visit allowance, matching stock and real receiving space. Each direction has its own cargo choice, applied on the next round trip.',
            'Existing licensed recordings and vanilla sound references were byte-checked; no new subjective listening claim is made.',
        ],
    }

    build_host_names = ('run_gradle.py', 'LoomHostSockets.java', 'full-validation.init.gradle',
                        'focused-gametest.init.gradle', 'package_transport_routes_release.py',
                        'write_transport_routes_validation.py', 'toolchain.json')
    api = BASELINE / 'mods/fabric-api-0.116.3+1.21.1.jar'
    required_inputs = [ROOT / 'tooling' / name for name in build_host_names]
    required_inputs += [PROJECT / 'art/transport_network/model-geometry-preview.png',
                        PROJECT / 'art/transport_network/provenance.json',
                        PROJECT / 'art/landing_orientation/orientation-preview.png',
                        PROJECT / 'art/landing_orientation/provenance.json', landing_audit_path, api]
    for path in required_inputs:
        require(path.is_file(), f'Required release evidence is missing: {path}')
    api_record = next((entry for entry in compat['original_mods'] if entry['filename'] == api.name), None)
    require(api_record is not None and api_record['sha256'] == sha(api), 'Included Fabric API differs from the tested production dependency')

    # Every validation guard above runs before the first release output is written.
    OUT.mkdir(parents=True, exist_ok=True)
    package.mkdir()
    report.write_text(json.dumps(validation, indent=2) + '\n')
    for name in ('README.md', 'CHANGELOG.md', 'VALIDATION.md', 'LICENSE', 'THIRD_PARTY_NOTICES.txt', 'AUDIO_CREDITS.txt', 'AUDIO_SOURCES.json'):
        copy(PROJECT / name, package / name)
    for folder in ('docs', 'licenses'):
        shutil.copytree(PROJECT / folder, package / folder)
    shutil.copytree(PROJECT, package / 'source/rivers-and-roots', ignore=shutil.ignore_patterns(*COPY_EXCLUDES))
    copy(mod, OUT / mod.name)
    copy(mod, package / 'mods' / mod.name)
    copy(api, package / 'mods' / api.name)
    copy(report, package / 'validation-evidence/validation.json')
    for path in evidence_files:
        copy(path, package / 'validation-evidence' / path.name)
    copy(PROJECT / 'art/transport_network/model-geometry-preview.png', package / 'validation-evidence/model-geometry-preview-1260.png')
    copy(audit_path, package / 'validation-evidence/retained-1260-transport-resource-audit.json')
    copy(PROJECT / 'art/transport_network/provenance.json', package / 'validation-evidence/retained-1260-transport-resource-provenance.json')
    copy(PROJECT / 'art/landing_orientation/orientation-preview.png', package / 'validation-evidence/landing-orientation-preview-1280.png')
    copy(landing_audit_path, package / 'validation-evidence/landing-orientation-resource-audit-1280.json')
    copy(PROJECT / 'art/landing_orientation/provenance.json', package / 'validation-evidence/landing-orientation-provenance-1280.json')
    for path in unit_files:
        copy(path, package / 'validation-evidence/junit' / path.name)
    for name in build_host_names:
        copy(ROOT / 'tooling' / name, package / 'validation-evidence/build-host' / name)
    for path in sorted(COMPAT.iterdir()):
        if path.is_file() and path.suffix in ('.log', '.json', '.py', '.gradle'):
            copy(path, package / 'validation-evidence/compatibility' / path.name)
    copy(compatibility_xml, package / 'validation-evidence/compatibility/gametest-results.xml')
    copy(addon, package / 'validation-evidence/compatibility' / addon.name)
    (package / 'START_HERE.txt').write_text(
        'RIVERS AND ROOTS 1.29.0 — CACHED ROUTES, FULLER HOLDS AND RETURN CARGO\n\n'
        'Minecraft Java 1.21.1 / Fabric / Java 21.\n'
        'Replace the old Rivers and Roots JAR with mods/rivers-and-roots-1.29.0.jar.\n'
        'Keep one Rivers and Roots version and Fabric API; a compatible API copy is included.\n'
        'Update clients and server together; the transport protocol requires matching versions.\n'
        'Existing boats, workers and cargo remain saved. Back up the world before updating.\n\n'
        'Open a Transport Hub to start searching between nearby loaded Delivery Landings.\n'
        'Thin glowing route lines appear progressively; nearby hubs share cached results.\n'
        'Click a line and Link route, then assign an empty crewed Transport Skiff in Fleet.\n'
        'Supply one worker at each landing and one aboard. Repeated visible handovers can\n'
        'fill the unlocked hold; the 16-item base parcel is one worker load, not one voyage.\n\n'
        'In Routes, choose A -> B or B -> A, select a hotbar Sample and Use filter.\n'
        'Any cargo clears only that direction. Enable Return cargo for goods collected at B.\n'
        'Existing routes start with return loading off. Changes apply next round trip.\n'
        'Use Fleet for Pause/Resume, Return and Clear. No route force-loads distant chunks.\n\n'
        'Read docs/UPDATING_TO_1.29.0.txt first for the changed route, loading and return controls.\n'
        'docs/RIVER_DELIVERIES.md contains setup, controls, physical upgrades and recipes.\n'
        'CHANGELOG.md explains the changes; VALIDATION.md records executed checks and limits.\n'
        'Editable source and retained asset/audio sources are under source/rivers-and-roots.\n'
        'Validation evidence includes complete gameplay reports and exact production JAR hashes.\n'
        'The validation test addon is evidence, not a normal gameplay mod to install.\n')

    require(sha(OUT / mod.name) == compat['mod_sha256'] == sha(package / 'mods' / mod.name),
            'Copied release JAR differs from the exact tested production JAR')
    for name, expected in source_hashes.items():
        require(sha(package / 'source/rivers-and-roots' / name) == expected, 'Copied source differs from validation: ' + name)
    require(baseline_snapshot() == baseline_before, 'The immutable 1.28 baseline changed during packaging')
    sums = file_manifest(package)
    (package / 'SHA256SUMS.json').write_text(json.dumps(sums, indent=2) + '\n')
    with zipfile.ZipFile(archive, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=6) as output:
        for path in sorted(package.rglob('*')):
            if path.is_file():
                output.write(path, path.relative_to(OUT))
    with zipfile.ZipFile(archive) as output:
        require(output.testzip() is None, 'Release ZIP integrity check failed')
        expected_paths = {NAME + '/' + name for name in sums} | {NAME + '/SHA256SUMS.json'}
        require(set(output.namelist()) == expected_paths, 'Release ZIP entries differ from the complete package manifest')
        for name, expected in sums.items():
            require(hashlib.sha256(output.read(NAME + '/' + name)).hexdigest() == expected, 'Archive checksum mismatch: ' + name)
        require(output.read(NAME + '/SHA256SUMS.json') == (package / 'SHA256SUMS.json').read_bytes(), 'Archive checksum manifest differs')
    result = {path.name: {'path': str(path), 'bytes': path.stat().st_size, 'sha256': sha(path)}
              for path in (OUT / mod.name, archive, report)}
    artifact_index.write_text(json.dumps(result, indent=2) + '\n')
    print(json.dumps(result, indent=2))


if __name__ == '__main__':
    main()

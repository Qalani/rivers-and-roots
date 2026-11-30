#!/usr/bin/env python3
"""Run production Fabric GameTests with original Lithium/C2ME release artifacts.

Only the project's own test addon is remapped by its normal Loom toolchain.
Official Fabric's GameTest MainMixin starts its headless TestServer before the
ordinary dedicated server can bind a listener. No development classpath/agent or
altered third-party dependency metadata is used. Never invokes Gradle.
"""
from pathlib import Path
import argparse,hashlib,io,json,os,re,shutil,subprocess,time,zipfile
import xml.etree.ElementTree as ET
from urllib.parse import quote
from urllib.request import Request,urlopen

ROOT=Path(__file__).resolve().parents[2]
HERE=Path(__file__).resolve().parent
PROJECT=ROOT/'work/rivers-and-roots'
CACHE=ROOT/'tooling/gradle-home/caches'
VERSION='1.29.0';MC='1.21.1';LOADER='0.20.1';API='0.116.3+1.21.1'


def sha(path):return hashlib.sha256(Path(path).read_bytes()).hexdigest()


def cached(coordinate,classifier=None):
    group,name,version,*extra=coordinate.split(':')
    classifier=classifier or (extra[0] if extra else None)
    namefile=f'{name}-{version}'+('-'+classifier if classifier else '')+'.jar'
    matches=list((CACHE/'modules-2/files-2.1'/group/name/version).glob('*/'+namefile))
    if len(matches)!=1:raise RuntimeError(f'Expected one cached {coordinate}, got {len(matches)}')
    return matches[0].resolve()


def extracted(archive,entry,destination,expected):
    raw=archive.read(entry)
    if hashlib.sha256(raw).hexdigest()!=expected:raise RuntimeError('Official bundler checksum mismatch: '+entry)
    destination.parent.mkdir(parents=True,exist_ok=True)
    if not destination.exists() or sha(destination)!=expected:destination.write_bytes(raw)
    return destination.resolve()


def fabric_dependency(dependency):
    try:p=cached(dependency['name'])
    except RuntimeError:
        group,name,version=dependency['name'].split(':')
        filename=f'{name}-{version}.jar'
        p=HERE/'compat-mods/loader-0.20.1/libraries'/group.replace('.','/')/name/version/filename
        if not p.exists() or sha(p)!=dependency['sha256']:
            url=dependency['url'].rstrip('/')+'/'+group.replace('.','/')+'/'+name+'/'+version+'/'+filename
            url=quote(url,safe=':/+%')
            raw=urlopen(Request(url,headers={'User-Agent':'RiversAndRoots-production-validation/1.29.0'}),timeout=40).read()
            if hashlib.sha256(raw).hexdigest()!=dependency['sha256']:raise RuntimeError('Official Fabric dependency checksum mismatch: '+dependency['name'])
            p.parent.mkdir(parents=True,exist_ok=True);p.write_bytes(raw)
    if sha(p)!=dependency['sha256']:raise RuntimeError('Fabric dependency checksum mismatch: '+dependency['name'])
    return p.resolve()


def prepare_runtime(run):
    bundle=CACHE/f'fabric-loom/{MC}/minecraft-server.jar';libraries=[]
    with zipfile.ZipFile(bundle) as archive:
        for line in archive.read('META-INF/libraries.list').decode().splitlines():
            expected,coordinate,relative=line.split('\t')
            path=extracted(archive,'META-INF/libraries/'+relative,run/'runtime/libraries'/relative,expected)
            libraries.append({'coordinate':coordinate,'path':str(path),'sha256':expected,'source':'official Minecraft server bundler'})
        rows=[line.split('\t') for line in archive.read('META-INF/versions.list').decode().splitlines()]
        expected,version,relative=next(row for row in rows if row[1]==MC)
        minecraft=extracted(archive,'META-INF/versions/'+relative,run/'runtime/versions'/relative,expected)
    loader=HERE/'compat-mods/loader-0.20.1/fabric-loader-0.20.1.jar'
    expected=(loader.with_suffix('.jar.sha256')).read_text().strip()
    if sha(loader)!=expected:raise RuntimeError('Loader differs from its official published SHA256')
    with zipfile.ZipFile(loader) as archive:installer=json.loads(archive.read('fabric-installer.json'))
    for dependency in installer['libraries']['common']+installer['libraries']['server']:
        path=fabric_dependency(dependency)
        libraries.append({'coordinate':dependency['name'],'path':str(path),'sha256':sha(path),'source':'official Fabric Loader installer manifest'})
    for coordinate,path in [(f'net.fabricmc:fabric-loader:{LOADER}',loader),(f'net.fabricmc:intermediary:{MC}',cached(f'net.fabricmc:intermediary:{MC}','v2'))]:
        libraries.append({'coordinate':coordinate,'path':str(path),'sha256':sha(path),'source':'official artifact'})
    classpath=os.pathsep.join([*[item['path'] for item in libraries],str(minecraft)])
    if '/build/classes/' in classpath or '/build/resources/' in classpath:raise RuntimeError('Development classpath contamination')
    result={'classpath':classpath,'main_class':installer['mainClass']['server'],'runtime_libraries':libraries,
            'minecraft_server_sha256':sha(minecraft),'official_server_bundle_sha256':sha(bundle),'loader_sha256':sha(loader)}
    (HERE/'production-compatibility-runtime.json').write_text(json.dumps(result,indent=2)+'\n')
    return result


def metadata(path):
    with zipfile.ZipFile(path) as archive:return json.loads(archive.read('fabric.mod.json'))


def assess_log_errors(text):
    """Keep host network limitations distinct from gameplay/runtime failures."""
    rows=text.splitlines();known=[];unexpected=[]
    for index,row in enumerate(rows):
        if '/ERROR]' not in row and 'Exception in thread' not in row:continue
        context='\n'.join(rows[index:index+25])
        if ('[Yggdrasil Key Fetcher/ERROR]: Failed to request yggdrasil public key' in row
                and 'Caused by: java.net.UnknownHostException: api.minecraftservices.com' in context):
            known.append({'log_line':row,'cause':'UnknownHostException: api.minecraftservices.com',
                          'scope':'The offline headless test host could not resolve the optional Mojang public-key service. Authentication is not tested; gameplay and byte-integrity checks remain required.'})
        else:unexpected.append(row)
    return {'known_environment_limitations':known,'unexpected_runtime_errors':unexpected,
            'raw_log_has_error_records':bool(known or unexpected)}


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--mod',type=Path,default=PROJECT/f'build/libs/rivers-and-roots-{VERSION}.jar')
    parser.add_argument('--test-mod',type=Path,default=HERE/f'production-gametest-jars/rivers-and-roots-{VERSION}-testmod.jar')
    parser.add_argument('--runtime-dir',type=Path,default=HERE/'production-compat-runtime')
    parser.add_argument('--timeout',type=int,default=3600)
    parser.add_argument('--prepare-runtime-only',action='store_true')
    parser.add_argument('--report-existing',action='store_true',help='Reassess an immutable captured log/XML without rerunning or changing the mod.')
    args=parser.parse_args()
    if args.report_existing:
        report_path=HERE/'production-compatibility.json';report=json.loads(report_path.read_text())
        if sha(report['log'])!=report['log_sha256'] or sha(report['junit_xml'])!=report['junit_xml_sha256']:
            raise RuntimeError('The captured runtime evidence changed')
        if sha(args.mod)!=report['mod_sha256'] or sha(args.test_mod)!=report['test_addon_sha256']:
            raise RuntimeError('The tested artifacts changed')
        observation=assess_log_errors(Path(report['log']).read_text(errors='replace'))
        report['log_observations']=observation
        if 'no_runtime_error_log' in report['checks']:
            report['initial_unclassified_log_check']=report['checks'].pop('no_runtime_error_log')
        report['checks']['no_unexpected_runtime_error_log']=not observation['unexpected_runtime_errors']
        report['passed']=all(report['checks'].values())
        report['report_reassessment']='Only the specifically observed offline public-key DNS failure is classified as an environment limitation; original logs, XML, hashes and all gameplay checks are unchanged.'
        report_path.write_text(json.dumps(report,indent=2)+'\n')
        (Path(report['working_directory'])/'report.json').write_text(json.dumps(report,indent=2)+'\n')
        print(json.dumps({'passed':report['passed'],'test_counts':report['test_counts'],'log_observations':observation},indent=2))
        return 0 if report['passed'] else 1
    run=args.runtime_dir.resolve();run.mkdir(parents=True,exist_ok=True)
    runtime=prepare_runtime(run)
    if args.prepare_runtime_only:
        print(json.dumps({'prepared':True,'minecraft':MC,'loader':LOADER,'runtime':str(run),'libraries':len(runtime['runtime_libraries'])}));return 0
    if any((run/name).exists() for name in ['world','world_nether','world_the_end']):
        raise RuntimeError('Use --runtime-dir with a fresh isolated directory; existing world retained')
    source=args.mod.resolve();testmod=args.test_mod.resolve()
    for path in [source,testmod]:
        with zipfile.ZipFile(path) as archive:
            manifest=archive.read('META-INF/MANIFEST.MF').decode()
            if 'Fabric-Mapping-Namespace: intermediary' not in manifest:raise RuntimeError('Expected remapped intermediary artifact: '+path.name)
    source_meta=metadata(source);test_meta=metadata(testmod)
    if source_meta['version']!=VERSION or source_meta['depends']['minecraft']!=MC:raise RuntimeError('Wrong production release')
    if test_meta['id']!='riversandroots-test':raise RuntimeError('Wrong test addon')
    selected=test_meta['entrypoints']['fabric-gametest'];source_tests=[]
    for name in selected:
        path=PROJECT/'src/gametest/java'/Path(name.replace('.','/')).with_suffix('.java')
        source_tests.append({'class':name,'source_sha256':sha(path),'expected_tests':len(re.findall(r'@GameTest\s*\(',path.read_text()))})
    expected_tests=sum(item['expected_tests'] for item in source_tests)
    api=cached(f'net.fabricmc.fabric-api:fabric-api:{API}')
    gametest=cached('net.fabricmc.fabric-api:fabric-gametest-api-v1:2.0.5+6fc22b9919')
    dependencies=json.loads((HERE/'compat-mods/compatibility-dependencies.json').read_text())['dependencies']
    originals=[source,testmod,api,gametest]
    for dependency in dependencies:
        path=HERE/'compat-mods'/dependency['filename']
        if sha(path)!=dependency['sha256']:raise RuntimeError('Changed official compatibility mod: '+path.name)
        originals.append(path)
    mods=run/'mods';mods.mkdir(exist_ok=True)
    if any(path.name not in {value.name for value in originals} for path in mods.glob('*.jar')):raise RuntimeError('Unexpected mod in isolated compatibility runtime')
    copies=[]
    for original in originals:
        target=mods/original.name;shutil.copy2(original,target)
        copies.append({'filename':original.name,'sha256':sha(original),'local_source':str(original),'metadata':metadata(original)})
    (run/'server.properties').write_text('server-ip=127.0.0.1\nserver-port=0\nonline-mode=false\nenable-status=false\nenable-query=false\nenable-rcon=false\nmax-tick-time=-1\n')
    # Fabric's official test-server mixin bypasses normal EULA/listener startup.
    (run/'eula.txt').write_text('eula=false\n')
    report_xml=run/'gametest-results.xml';report_xml.unlink(missing_ok=True)
    java=ROOT/'tooling/jdk-21/bin/java';java_version=subprocess.run([str(java),'-version'],capture_output=True,text=True,check=True).stderr.strip()
    command=[str(java),'-Xms256m','-Xmx2G','-XX:ActiveProcessorCount=4','-Dfabric-api.gametest',
             '-Dfabric-api.gametest.report-file='+str(report_xml),'-cp',runtime['classpath'],runtime['main_class'],'--nogui']
    log=HERE/'production-compatibility.log';report_path=HERE/'production-compatibility.json'
    started=time.monotonic();timeout=False;before=sha(source);test_before=sha(testmod)
    with log.open('w') as output:
        try:result=subprocess.run(command,cwd=run,stdout=output,stderr=subprocess.STDOUT,timeout=args.timeout)
        except subprocess.TimeoutExpired:timeout=True;result=None
    text=log.read_text(errors='replace');tests=[]
    if report_xml.exists():
        for case in ET.parse(report_xml).getroot().iter('testcase'):
            tests.append({'name':case.attrib.get('name'),'classname':case.attrib.get('classname'),
                          'failure':case.find('failure') is not None,'error':case.find('error') is not None,'skipped':case.find('skipped') is not None})
    counts={'tests':len(tests),'failures':sum(t['failure'] for t in tests),'errors':sum(t['error'] for t in tests),'skipped':sum(t['skipped'] for t in tests),'expected':expected_tests}
    optional=[]
    c2me=next(p for p in originals if p.name.startswith('c2me-'))
    with zipfile.ZipFile(c2me) as outer:
        parent=json.loads(outer.read('fabric.mod.json'))
        for nested in parent.get('jars',[]):
            with zipfile.ZipFile(io.BytesIO(outer.read(nested['file']))) as inner:
                if 'fabric.mod.json' not in inner.namelist():continue
                value=json.loads(inner.read('fabric.mod.json'));modid=value['id']
                listed=f"- {modid} {value['version']}" in text
                if not listed:
                    java_constraint=value.get('depends',{}).get('java');environment=value.get('environment','*')
                    reason=('Declared Java requirement '+java_constraint+' is unmet by Java 21' if java_constraint=='>=25'
                            else 'Client-only environment on a headless server' if environment=='client'
                            else 'Not listed by Fabric in this run; no exclusion reason inferred')
                    optional.append({'id':modid,'version':value['version'],'loaded':False,'declared_environment':environment,
                                     'declared_dependencies':value.get('depends',{}),'reason':reason})
    checks={'normal_exit':result is not None and result.returncode==0,'expected_test_count':counts['tests']==expected_tests and expected_tests>0,
            'all_tests_passed':counts['tests']>0 and counts['failures']==counts['errors']==counts['skipped']==0,
            'fabric_test_server_started':'Starting test server' in text,
            'correct_loader':f'Loading Minecraft {MC} with Fabric Loader {LOADER}' in text,
            'mod_initializer_completed':f'Rivers and Roots {VERSION}:' in text,
            'lithium_loaded':'- lithium 0.15.4+mc1.21.1' in text,'c2me_loaded':'- c2me 0.4.0-alpha.0.30+1.21.1' in text,
            'production_bytes_unchanged':before==sha(source)==sha(mods/source.name),
            'test_addon_bytes_unchanged':test_before==sha(testmod)==sha(mods/testmod.name),
            'original_dependency_bytes':all(sha(mods/p.name)==sha(p) for p in originals),
            'no_public_listener':'Starting Minecraft server on' not in text,
            'no_manual_eula_acceptance':'eula=true' not in (run/'eula.txt').read_text(),
            'no_unexpected_runtime_error_log':not assess_log_errors(text)['unexpected_runtime_errors']}
    report={'release':VERSION,'passed':all(checks.values()),'checks':checks,'test_count':len(tests),'test_counts':counts,'tests':tests,
            'exit_code':None if result is None else result.returncode,'timeout':timeout,'elapsed_seconds':round(time.monotonic()-started,3),
            'minecraft':MC,'loader':LOADER,'fabric_api':API,'java':java_version,'command':command,'working_directory':str(run),
            'scope':'Real production Fabric headless GameTestServer; original optional performance mods, production mod and remapped own test addon. No development classpath or public server listener.',
            'mod_sha256':before,'test_addon_sha256':test_before,'original_mods':copies,'dependencies':dependencies,
            'unselected_optional_nested_modules':optional,'selected_test_sources':source_tests,'runtime':runtime,
            'log':str(log),'log_sha256':sha(log),'junit_xml':str(report_xml),'junit_xml_sha256':sha(report_xml) if report_xml.exists() else None,
            'log_observations':assess_log_errors(text),
            'development_harness_limitation':'The official C2ME artifact declares Loom1.17.21, which the stable source Loom1.10.5 correctly refuses to remap. Production validation loads original artifacts; no third-party metadata guard is bypassed.'}
    report_path.write_text(json.dumps(report,indent=2)+'\n');(run/'report.json').write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({key:report[key] for key in ['passed','checks','test_counts','exit_code','elapsed_seconds','mod_sha256','test_addon_sha256','unselected_optional_nested_modules']},indent=2))
    return 0 if report['passed'] else 1

if __name__=='__main__':raise SystemExit(main())

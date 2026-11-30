#!/usr/bin/env python3
"""Load the exact remapped release through ordinary Fabric KnotServer --initSettings.

No development classes, test mod, Java agent, accepted EULA, public listener, or
Minecraft world are involved. Libraries come from the official downloaded server
bundler and Fabric Loader's embedded installer manifest, with SHA-256 verified.
The script reuses the workspace's existing pinned dependency cache; no download.
"""
from pathlib import Path
import argparse,hashlib,json,os,shutil,subprocess,time,zipfile
PROJECT=Path(__file__).resolve().parents[2]
VERSION='1.16.0';MC='1.21.1';LOADER='0.16.14';API='0.116.3+1.21.1'

def sha(path):
    return hashlib.sha256(Path(path).read_bytes()).hexdigest()

def cached(cache,coordinate,classifier=None):
    group,name,version,*suffix=coordinate.split(':')
    if classifier is None and suffix:classifier=suffix[0]
    filename=f'{name}-{version}'+('-'+classifier if classifier else '')+'.jar'
    matches=list((cache/'modules-2/files-2.1'/group/name/version).glob('*/'+filename))
    if len(matches)!=1:raise RuntimeError(f'Expected one cached {coordinate}, got {len(matches)}')
    return matches[0].resolve()

def extract_verified(archive,entry,destination,expected):
    data=archive.read(entry)
    if hashlib.sha256(data).hexdigest()!=expected:raise RuntimeError('Official bundle checksum mismatch: '+entry)
    destination.parent.mkdir(parents=True,exist_ok=True)
    if not destination.exists() or sha(destination)!=expected:destination.write_bytes(data)
    return destination.resolve()

def main():
    parser=argparse.ArgumentParser();parser.add_argument('--workspace',type=Path);parser.add_argument('--mod',type=Path)
    parser.add_argument('--runtime-dir',type=Path);parser.add_argument('--java',type=Path);args=parser.parse_args()
    workspace=args.workspace or next((p for p in PROJECT.parents if (p/'tooling/gradle-home/caches').is_dir()),None)
    if workspace is None:raise RuntimeError('Pass --workspace pointing to the existing tooling dependency cache')
    workspace=workspace.resolve();cache=workspace/'tooling/gradle-home/caches'
    run=(args.runtime_dir or workspace/'validation/production-server-1160').resolve()
    run.mkdir(parents=True,exist_ok=True)
    if any((run/name).exists() for name in ['world','world_nether','world_the_end']):
        raise RuntimeError('Refusing to use a directory containing an existing Minecraft world')
    java=(args.java or workspace/'tooling/jdk-21/bin/java').resolve()
    source=(args.mod or PROJECT/f'build/libs/rivers-and-roots-{VERSION}.jar').resolve()
    if not source.is_file():raise RuntimeError('Production JAR has not been built')
    with zipfile.ZipFile(source) as archive:
        metadata=json.loads(archive.read('fabric.mod.json'))
        manifest=archive.read('META-INF/MANIFEST.MF').decode()
        if metadata['version']!=VERSION or metadata['depends']['minecraft']!=MC:raise RuntimeError('Wrong release JAR')
        if 'Fabric-Mapping-Namespace: intermediary' not in manifest:raise RuntimeError('Expected final remapped intermediary production JAR')
    mods=run/'mods';mods.mkdir(exist_ok=True)
    api=cached(cache,f'net.fabricmc.fabric-api:fabric-api:{API}')
    if any(p.name not in {source.name,api.name} for p in mods.glob('*.jar')):
        raise RuntimeError('Isolated production smoke directory contains unexpected mods')
    mod=mods/source.name;shutil.copy2(source,mod);shutil.copy2(api,mods/api.name)
    (run/'server.properties').write_text('server-ip=127.0.0.1\nserver-port=0\n')
    # --initSettings exits before accepting the EULA or creating a server world.
    (run/'eula.txt').write_text('eula=false\n')
    bundle=cache/f'fabric-loom/{MC}/minecraft-server.jar';libraries=[]
    with zipfile.ZipFile(bundle) as archive:
        for line in archive.read('META-INF/libraries.list').decode().splitlines():
            expected,coordinate,relative=line.split('\t')
            path=extract_verified(archive,'META-INF/libraries/'+relative,run/'runtime/libraries'/relative,expected)
            libraries.append({'coordinate':coordinate,'path':str(path),'sha256':expected,'source':'official Minecraft server bundler'})
        entries=[line.split('\t') for line in archive.read('META-INF/versions.list').decode().splitlines()]
        expected,version,relative=next(entry for entry in entries if entry[1]==MC)
        minecraft=extract_verified(archive,'META-INF/versions/'+relative,run/'runtime/versions'/relative,expected)
    loader=cached(cache,f'net.fabricmc:fabric-loader:{LOADER}')
    with zipfile.ZipFile(loader) as archive:installer=json.loads(archive.read('fabric-installer.json'))
    for dependency in installer['libraries']['common']+installer['libraries']['server']:
        path=cached(cache,dependency['name'])
        if sha(path)!=dependency['sha256']:raise RuntimeError('Fabric dependency checksum mismatch: '+dependency['name'])
        libraries.append({'coordinate':dependency['name'],'path':str(path),'sha256':sha(path),'source':'Fabric Loader embedded installer manifest'})
    for coordinate,path in [(f'net.fabricmc:fabric-loader:{LOADER}',loader),(f'net.fabricmc:intermediary:{MC}',cached(cache,f'net.fabricmc:intermediary:{MC}','v2'))]:
        libraries.append({'coordinate':coordinate,'path':str(path),'sha256':sha(path),'source':'pinned Gradle dependency cache'})
    classpath=os.pathsep.join([*[d['path'] for d in libraries],str(minecraft)])
    if '/build/classes/' in classpath or '/build/resources/' in classpath:raise RuntimeError('Development classpath contamination')
    java_version=subprocess.run([str(java),'-version'],capture_output=True,text=True,check=True).stderr.strip()
    command=[str(java),'-Xms128m','-Xmx1G','-XX:ActiveProcessorCount=4','-cp',classpath,installer['mainClass']['server'],'--initSettings']
    dest=Path(__file__).parent;log=dest/'production_smoke.log';report_path=dest/'production_smoke.json'
    before=sha(source);started=time.monotonic();timeout=False
    with log.open('w') as output:
        try:result=subprocess.run(command,cwd=run,stdout=output,stderr=subprocess.STDOUT,timeout=180)
        except subprocess.TimeoutExpired:timeout=True;result=None
    text=log.read_text();after=sha(source)
    checks={'normal_exit':result is not None and result.returncode==0,'release_bytes_unchanged':before==after==sha(mod),
            'correct_loader':f'Loading Minecraft {MC} with Fabric Loader {LOADER}' in text,
            'mod_initializer_completed':f'Rivers and Roots {VERSION}:' in text,
            'settings_initialized':"Initialized '" in text and "server.properties' and '" in text and "eula.txt'" in text,
            'exactly_two_mod_jars':len(list(mods.glob('*.jar')))==2,
            'no_world_created':not(run/'world').exists(),'eula_not_accepted':'eula=true' not in (run/'eula.txt').read_text(),
            'no_server_listener_start':'Starting Minecraft server on' not in text,
            'no_error_log':'/ERROR]' not in text and 'Exception in thread' not in text}
    report={'release':VERSION,'passed':all(checks.values()),'checks':checks,'exit_code':None if result is None else result.returncode,
            'timeout':timeout,'elapsed_seconds':round(time.monotonic()-started,3),'minecraft':MC,'loader':LOADER,'fabric_api':API,
            'java':java_version,'scope':'Exact remapped production JAR loaded and initialized by ordinary Fabric SERVER --initSettings; no gameplay/world or public server started.',
            'command':command,'working_directory':str(run),'mod_sha256':before,'mod_sha256_after':after,'copied_mod_sha256':sha(mod),
            'fabric_api_sha256':sha(api),'minecraft_server_sha256':sha(minecraft),'official_server_bundle_sha256':sha(bundle),
            'runtime_libraries':libraries,'log':str(log),'log_sha256':sha(log)}
    report_path.write_text(json.dumps(report,indent=2)+'\n');(run/'report.json').write_text(json.dumps(report,indent=2)+'\n')
    print(json.dumps({key:report[key] for key in ['release','passed','checks','exit_code','elapsed_seconds','mod_sha256']},indent=2))
    return 0 if report['passed'] else 1
if __name__=='__main__':raise SystemExit(main())

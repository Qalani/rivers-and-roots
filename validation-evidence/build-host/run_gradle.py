from pathlib import Path
import os, subprocess, sys
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parent.parent
env = dict(os.environ)
env['JAVA_HOME'] = str(ROOT / 'tooling/jdk-21')
env['PATH'] = str(ROOT/'tooling/jdk-21/bin') + os.pathsep + env.get('PATH', '')
env['GRADLE_USER_HOME'] = str(ROOT / 'tooling/gradle-home')
jvmargs = '-Xmx2G -XX:ActiveProcessorCount=4'
if (ROOT/'tooling/loom-host-sockets.jar').is_file():
    jvmargs += ' -javaagent:' + str(ROOT/'tooling/loom-host-sockets.jar') + '=unsupported'
truststore = Path('/etc/ssl/certs/java/cacerts')
if truststore.is_file(): jvmargs += ' -Djavax.net.ssl.trustStore=' + str(truststore)
proxy_options = []
for protocol in ('http', 'https'):
    proxy = urlsplit(env.get(protocol.upper()+'_PROXY', ''))
    if proxy.hostname and proxy.port:
        proxy_options += ['-D'+protocol+'.proxyHost='+proxy.hostname,
                          '-D'+protocol+'.proxyPort='+str(proxy.port)]
cmd = [str(ROOT/'tooling/gradle-8.12/bin/gradle'), '--no-daemon', '--max-workers=4',
       '-Dorg.gradle.internal.instrumentation.agent=false',
       '-Dorg.gradle.jvmargs='+jvmargs, *proxy_options, *sys.argv[1:]]
raise SystemExit(subprocess.call(cmd, cwd=ROOT/'work/rivers-and-roots', env=env))

"""Run HTTP status fault contracts against disposable production-service JVMs.
Only the isolated JVMs are affected. Existing Docker services are never stopped.
Production service sources are copied unchanged into target/ for building.
"""
from pathlib import Path
import argparse, json, os, shutil, subprocess, time, urllib.request, zipfile, hashlib, re

ROOT=Path(__file__).resolve().parent.parent
parser=argparse.ArgumentParser()
parser.add_argument('--maven-repository',default=str(Path.home()/'.m2/repository'))
parser.add_argument('--database-url',default='jdbc:postgresql://localhost:5432/smp_db')
parser.add_argument('--existing-gateway',default='http://localhost:8080')
parser.add_argument('--cards-url',default='http://localhost:8081')
parser.add_argument('--bin-url',default='http://localhost:8096')
parser.add_argument('--switch-validation-only',action='store_true')
parser.add_argument('--validation-only',action='store_true')
parser.add_argument('--skip-build',action='store_true')
parser.add_argument('--prepare-only',action='store_true')
parser.add_argument('--round-number',type=int,choices=[1,2,3],help='Archive a single stage in the corresponding complete run')
parser.add_argument('--runs',type=int,choices=[1,2,3],default=3)
args=parser.parse_args()
REPO=Path(args.maven_repository)
WORK=ROOT/'services/api-tests/target/http-status-fixtures'
EVIDENCE=ROOT/('services/api-tests/target/evidence/switch-validation' if args.switch_validation_only else 'services/api-tests/target/evidence/validation-debug' if args.validation_only else 'services/api-tests/target/evidence/http-status')
if args.round_number:
    if args.runs != 1 or args.validation_only or args.switch_validation_only:
        parser.error('--round-number requires a single full HTTP stage')
    EVIDENCE=ROOT/'services/api-tests/target/evidence/full'/f'run-{args.round_number}'/'http-status'
SUITES=['SwitchValidationIT'] if args.switch_validation_only else ['ValidationContractsIT'] if args.validation_only else ['HttpStatusContractsIT','ContentNegotiationIT','BusinessDeclinePathsIT','ValidationContractsIT','SwitchValidationIT']
WORK.mkdir(parents=True,exist_ok=True);EVIDENCE.mkdir(parents=True,exist_ok=True)
MVN=shutil.which('mvn') or shutil.which('mvn.cmd')
JAVA=shutil.which('java'); JAVAC=shutil.which('javac')
MODULES=['common','gateway','card-management','authorization','transaction-logger','terminal-simulator','merchant-acquirer','switch']
BUILD=WORK/'build'

def command(cmd,log):
    with (EVIDENCE/log).open('w',encoding='utf-8') as out:
        result=subprocess.run(cmd,cwd=ROOT,stdout=out,stderr=subprocess.STDOUT)
    if result.returncode:raise RuntimeError('Command failed; see '+str(EVIDENCE/log))

if not args.skip_build:
    if BUILD.exists():
        allowed=(ROOT/'services/api-tests/target').resolve()
        if not BUILD.resolve().is_relative_to(allowed) or BUILD.name!='build':
            raise RuntimeError('Refusing to remove an unexpected build directory')
        shutil.rmtree(BUILD)
    BUILD.mkdir(exist_ok=True)
    shutil.copy2(ROOT/'services/pom.xml',BUILD/'pom.xml')
    # The parent enumerates all modules; POM-only copies make reactor selection reproducible.
    for pom in (ROOT/'services').glob('*/pom.xml'):
        destination=BUILD/pom.parent.name/'pom.xml'
        destination.parent.mkdir(parents=True,exist_ok=True);shutil.copy2(pom,destination)
    for module in MODULES:
        shutil.copytree(ROOT/'services'/module/'src/main',BUILD/module/'src/main',dirs_exist_ok=True)
    command([MVN,'-f',str(BUILD/'pom.xml'),'-Pall','-pl',','.join(MODULES),'-am','package',
        '-Dmaven.test.skip=true','-Dcheckstyle.skip=true','-Dmaven.repo.local='+str(REPO),'-B','-ntp'],'fixture-build.txt')

# Cached jars may only be reused while the copied production sources still match.
if args.skip_build:
    for module in MODULES:
        current=ROOT/'services'/module/'src/main'
        cached=BUILD/module/'src/main'
        names={p.relative_to(current) for p in current.rglob('*') if p.is_file()}
        old_names={p.relative_to(cached) for p in cached.rglob('*') if p.is_file()}
        if names!=old_names or any((current/n).read_bytes()!=(cached/n).read_bytes() for n in names):
            raise RuntimeError('Production sources changed; rerun without --skip-build: '+module)
applications={}
for module in MODULES:
    if module=='common':continue
    jar=BUILD/module/'target'/f'{module}-1.0.0.jar'
    if not jar.exists():raise RuntimeError('Missing production service jar: '+str(jar))
    destination=WORK/'apps'/module;destination.mkdir(parents=True,exist_ok=True)
    with zipfile.ZipFile(jar) as z:
        manifest=z.read('META-INF/MANIFEST.MF').decode()
        main=re.search(r'^Start-Class: (.+)$',manifest,re.M)[1].strip()
        for member in z.namelist():
            if member.startswith(('BOOT-INF/classes/','BOOT-INF/lib/')):z.extract(member,destination)
    applications[module]=(destination,main)

launcher=ROOT/'services/api-tests/src/fixture/java/com/processing/apifixture/FaultFixtureLauncher.java'
classes=WORK/'launcher-classes';classes.mkdir(exist_ok=True)
logger=applications['transaction-logger'][0]
classpath=os.pathsep.join([str(logger/'BOOT-INF/classes'),str(logger/'BOOT-INF/lib/*')])
command([JAVAC,'--release','21','-proc:none','-cp',classpath,'-d',str(classes),str(launcher)],'compile-launcher.txt')
hashes={p.relative_to(ROOT).as_posix():hashlib.sha256(p.read_bytes()).hexdigest()
    for module in MODULES for p in (ROOT/'services'/module/'src/main').rglob('*') if p.is_file()}
(EVIDENCE/'production-source-sha256.json').write_text(json.dumps(hashes,indent=2),encoding='utf-8')
if args.prepare_only:
    print('Built production service copies and test-only launcher.');raise SystemExit(0)

ports={'gateway':18100,'card-management':18101,'authorization':18103,'transaction-logger':18108,
       'terminal-simulator':18105,'merchant-acquirer':18104,'switch':18102}
controls={name:port+1000 for name,port in ports.items()}
processes=[];streams=[]
try:
    for module in ports:
        directory,main=applications[module]
        cp=os.pathsep.join([str(classes),str(directory/'BOOT-INF/classes'),str(directory/'BOOT-INF/lib/*')])
        options=['--server.address=127.0.0.1','--server.port='+str(ports[module]),
            '--spring.datasource.url='+args.database_url,'--spring.datasource.username=smp_user','--spring.datasource.password=smp_password',
            '--spring.datasource.hikari.maximum-pool-size=2','--spring.datasource.hikari.minimum-idle=0',
            '--spring.datasource.hikari.connection-timeout=2000','--spring.flyway.enabled=false',
            '--spring.jpa.hibernate.ddl-auto=none','--spring.rabbitmq.listener.simple.auto-startup=false',
            '--spring.rabbitmq.listener.direct.auto-startup=false','--spring.rabbitmq.dynamic=false',
            '--app.metrics.scheduler.enabled=false','--spring.main.banner-mode=off']
        if module=='gateway':
            options += ['--'+key+'=http://localhost:19110' for key in
                ['SWITCH_URL','AUTH_URL','CARD_MGMT_URL','LOGGER_URL','TERMINAL_SIM_URL','MERCHANT_SIM_URL']]
            options += ['--gateway.shutdown.drain-period=2s',
                        '--gateway.rate-limit.transactions.capacity=10000','--gateway.rate-limit.transactions.refill-per-second=10000',
                        '--gateway.circuit-breaker.failure-threshold=100000','--management.health.diskspace.threshold=1000TB']
        elif module=='authorization':
            options += ['--card-management.url='+args.existing_gateway,'--bin-lookup.url='+args.bin_url,'--services-to-health-check=http://localhost:19110']
        log=(EVIDENCE/(module+'-process.txt')).open('w',encoding='utf-8');streams.append(log)
        proc=subprocess.Popen([JAVA,'-Xmx256m','-Duser.language=en','-Duser.country=US','-Dfixture.controlPort='+str(controls[module]),'-cp',cp,
            'com.processing.apifixture.FaultFixtureLauncher',main,*options],cwd=WORK,stdout=log,stderr=subprocess.STDOUT)
        processes.append((module,proc))
    deadline=time.monotonic()+180
    pending=set(ports)
    while pending:
        for module,proc in processes:
            if proc.poll() is not None:raise RuntimeError(module+' exited; see process log')
            if module not in pending:continue
            try:
                with urllib.request.urlopen('http://localhost:'+str(controls[module])+'/fault',timeout=1) as response:
                    if json.load(response)['ready']:pending.remove(module)
            except Exception:pass
        if time.monotonic()>deadline:raise RuntimeError('Fixture startup timeout: '+str(pending))
        if pending:time.sleep(.2) # Process readiness only; HTTP tests use Awaitility.
    print('All seven isolated service JVMs ready.',flush=True)
    test_command=[MVN,'-f',str(ROOT/'services/pom.xml'),'-Papi-tests','test','-Dtest='+','.join(SUITES),
        '-Dapi.statusFixtures=true','-Dapi.gateway='+args.existing_gateway,'-Dapi.cards='+args.cards_url,'-Dapi.bin='+args.bin_url,'-Dcheckstyle.skip=true',
        '-Dmaven.repo.local='+str(REPO),'-B','-ntp']
    for module,port in ports.items():
        test_command+=['-Dfixture.'+module+'=http://localhost:'+str(port),
                       '-Dfixture.control.'+module+'=http://localhost:'+str(controls[module])]
    import xml.etree.ElementTree as ET
    runs=[]
    for run in ([args.round_number] if args.round_number else range(1,args.runs+1)):
        command(test_command,'http-status-tests-'+str(run)+'.txt')
        totals={k:0 for k in ['tests','failures','errors','skipped']};scenarios=[]
        for name in SUITES:
            report=ROOT/('services/api-tests/target/surefire-reports/TEST-com.processing.api.'+name+'.xml')
            shutil.copy2(report,EVIDENCE/('run-'+str(run)+'-'+report.name))
            suite=ET.parse(report).getroot()
            for key in totals:totals[key]+=int(suite.get(key,'0'))
            if any(int(suite.get(k,'0')) for k in ['failures','errors','skipped']):raise RuntimeError('Fault suite not fully green')
            for case in suite.findall('testcase'):
                for output in case.findall('system-out'):
                    for line in (output.text or '').splitlines():
                        if line.startswith('HTTP_STATUS_EVIDENCE '):
                            observed=json.loads(line.split(' ',1)[1]);observed['test']=name+'.'+case.get('name')
                            scenarios.append(observed)
        runs.append({'run':run,**totals,'scenarios':scenarios})
        print('Passed HTTP status run',run,':',totals['tests'],'checks;',len(scenarios),'recorded responses',flush=True)
    evidence={'runs':runs,'fixture_source_sha256':{p.relative_to(ROOT).as_posix():hashlib.sha256(p.read_bytes()).hexdigest()
              for p in [launcher,ROOT/'services/api-tests/src/test/java/com/processing/api/HttpStatusContractsIT.java',
                         ROOT/'services/api-tests/src/test/java/com/processing/api/ContentNegotiationIT.java',
                         ROOT/'services/api-tests/src/test/java/com/processing/api/BusinessDeclinePathsIT.java',
                         ROOT/'services/api-tests/src/test/java/com/processing/api/ValidationContractsIT.java',
                         ROOT/'services/api-tests/src/test/java/com/processing/api/SwitchValidationIT.java',
                         ROOT/'services/api-tests/src/test/java/com/processing/api/InternalValidationTest.java',
                         ROOT/'services/api-tests/src/test/resources/validation-cases.json',
                         ROOT/'services/api-tests/src/test/java/com/processing/api/support/StatusFixtures.java']}}
    (EVIDENCE/'observed-statuses.json').write_text(json.dumps(evidence,ensure_ascii=False,indent=2),encoding='utf-8')
finally:
    for module,proc in reversed(processes):
        proc.terminate()
    for module,proc in reversed(processes):
        try:proc.wait(timeout=12)
        except subprocess.TimeoutExpired:proc.kill();proc.wait()
    for stream in streams:stream.close()

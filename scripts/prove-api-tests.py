"""Prove red/green behavior using real HTTP tests. Run while the HTTP stack is up.

Only test assertions are temporarily edited (always restored). The dedup mutant
is compiled into a COPY of the Logger jar; service sources are never changed.
Java 21, Maven and Python 3 required. No SQL or AMQP client is used.
"""
import argparse
import json
import os
from pathlib import Path
import shutil
import subprocess
import time
import urllib.request
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parent.parent
parser = argparse.ArgumentParser()
parser.add_argument('--maven-repository', default=str(Path.home()/'.m2/repository'))
parser.add_argument('--database-url', default='jdbc:postgresql://localhost:5432/smp_db')
parser.add_argument('--gateway-url', default='http://localhost:8080')
parser.add_argument('--logger-url', default='http://localhost:8088')
args = parser.parse_args()
REPO = Path(args.maven_repository)
OUT = ROOT/'services/api-tests/target/evidence/mutations'
OUT.mkdir(parents=True, exist_ok=True)
MVN = shutil.which('mvn') or shutil.which('mvn.cmd')
JAVA = shutil.which('java')
JAVAC = shutil.which('javac')
JAR = shutil.which('jar')
if not all((MVN, JAVA, JAVAC, JAR)):
    raise SystemExit('Maven and JDK 21 must be available on PATH')
results = []

def maven_test(selector, name, logger=None):
    command = [MVN, '-f', str(ROOT/'services/pom.xml'), '-Papi-tests', 'test', '-B', '-ntp',
               '-Dcheckstyle.skip=true', '-Dmaven.repo.local='+str(REPO), '-Dtest='+selector,
               '-Dapi.gateway='+args.gateway_url, '-Dapi.logger='+(logger or args.logger_url)]
    with (OUT/(name+'.txt')).open('w', encoding='utf-8') as log:
        process = subprocess.run(command, cwd=ROOT, stdout=log, stderr=subprocess.STDOUT)
    summaries=[]
    for path in (ROOT/'services/api-tests/target/surefire-reports').glob('TEST-*.xml'):
        suite=ET.parse(path).getroot()
        # A new report only: matching test selector avoids stale reports.
        if suite.attrib.get('name','').rsplit('.',1)[-1] != selector.split('#')[0]:
            continue
        summaries.append({k:suite.attrib[k] for k in ['name','tests','failures','errors','skipped']})
        shutil.copy2(path,OUT/(name+'-'+path.name))
    return process.returncode, summaries

def prove_assertion(relative, old, new, selector, name):
    source=ROOT/relative
    original=source.read_bytes()
    try:
        text=original.decode('utf-8')
        if old not in text: raise RuntimeError('Mutation target not found: '+name)
        source.write_text(text.replace(old,new,1),encoding='utf-8')
        code, reports=maven_test(selector,name+'-red')
        if code==0 or not any(int(r['failures'])>0 for r in reports):
            raise RuntimeError('Mutant survived or did not produce an assertion failure: '+name)
        results.append({'mutation':name,'red_exit':code,'red':reports})
    finally:
        source.write_bytes(original)
    code, reports=maven_test(selector,name+'-green')
    if code: raise RuntimeError('Restored test is not green: '+name)
    results[-1]['restored']=reports
    (OUT/'summary.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')

base='services/api-tests/src/test/java/com/processing/api/'
prove_assertion(base+'GatewayTest.java', 'equalTo("gateway")', 'equalTo("broken-gateway")',
                'GatewayTest#healthContract','health-service')
prove_assertion(base+'CardsTest.java', 'body("availableBalance", equalTo(1000000))',
                'body("availableBalance", equalTo(999999))', 'CardsTest#createReadPatchAndCache', 'card-balance')

# Compile a genuine disabled-deduplication service mutant into a disposable jar.
original_jar=ROOT/'services/transaction-logger/target/transaction-logger-1.0.0.jar'
if not original_jar.exists():
    command=[MVN,'-f',str(ROOT/'services/pom.xml'),'-Ptransaction-logger','-pl','transaction-logger','-am',
             'package','-Dmaven.test.skip=true','-Dcheckstyle.skip=true','-Dmaven.repo.local='+str(REPO),'-B','-ntp']
    with (OUT/'logger-build.txt').open('w',encoding='utf-8') as log:
        subprocess.run(command,cwd=ROOT,stdout=log,stderr=subprocess.STDOUT,check=True)
scratch=OUT/'logger-mutant'
scratch.mkdir(exist_ok=True)
with zipfile.ZipFile(original_jar) as archive:
    for member in archive.namelist():
        if member.startswith(('BOOT-INF/classes/','BOOT-INF/lib/')):
            archive.extract(member,scratch)
source=ROOT/'services/transaction-logger/src/main/java/com/processing/transactionlogger/service/TransactionService.java'
mutated=source.read_text(encoding='utf-8')
mutated=mutated.replace('Optional<Transaction> existingTransaction = transactionRepository.findById(request.id());',
                        'Optional<Transaction> existingTransaction = Optional.empty();')
mutated=mutated.replace('return transactionRepository.findById(request.id())', 'return Optional.<Transaction>empty()')
if mutated==source.read_text(encoding='utf-8'): raise RuntimeError('Dedup mutation target not found')
mutant_source=scratch/'src/TransactionService.java'
mutant_source.parent.mkdir(exist_ok=True)
mutant_source.write_text(mutated,encoding='utf-8')
lombok=REPO/'org/projectlombok/lombok/1.18.38/lombok-1.18.38.jar'
classpath=os.pathsep.join(map(str,[scratch/'BOOT-INF/classes',*sorted((scratch/'BOOT-INF/lib').glob('*.jar')),lombok]))
compiled=scratch/'compiled/BOOT-INF/classes'
compiled.mkdir(parents=True,exist_ok=True)
with (OUT/'compile-mutant.txt').open('w',encoding='utf-8') as log:
    subprocess.run([JAVAC,'--release','21','-cp',classpath,'-processorpath',str(lombok),
                    '-d',str(compiled),str(mutant_source)],stdout=log,stderr=subprocess.STDOUT,check=True)
mutant_jar=scratch/'logger-mutant.jar'
shutil.copy2(original_jar,mutant_jar)
subprocess.run([JAR,'--update','--file',str(mutant_jar),'-C',str(scratch/'compiled'),
                'BOOT-INF/classes/com/processing/transactionlogger/service/TransactionService.class'],check=True)
with (OUT/'mutant-process.txt').open('w',encoding='utf-8') as log:
    process=subprocess.Popen([JAVA,'-jar',str(mutant_jar),'--server.port=18098','--server.address=127.0.0.1',
        '--spring.datasource.url='+args.database_url,'--spring.datasource.username=smp_user',
        '--spring.datasource.password=smp_password','--spring.rabbitmq.listener.simple.auto-startup=false',
        '--spring.rabbitmq.listener.direct.auto-startup=false','--spring.rabbitmq.dynamic=false'],
        cwd=ROOT,stdout=log,stderr=subprocess.STDOUT)
    try:
        deadline=time.monotonic()+60
        while True:
            if process.poll() is not None: raise RuntimeError('Mutant process exited before ready')
            try:
                with urllib.request.urlopen('http://localhost:18098/health',timeout=1) as response:
                    if response.status==200: break
            except Exception:
                if time.monotonic()>deadline: raise RuntimeError('Mutant startup timeout')
                time.sleep(0.2)  # Process readiness only; API tests use Awaitility.
        code,reports=maven_test('LoggerTest#idempotentDelivery','dedup-disabled-red','http://localhost:18098')
        if code==0 or not any(int(r['failures'])>0 for r in reports):
            raise RuntimeError('Disabled deduplication mutant survived')
        results.append({'mutation':'dedup-disabled','red_exit':code,'red':reports})
    finally:
        process.terminate()
        try: process.wait(timeout=15)
        except subprocess.TimeoutExpired: process.kill(); process.wait()
code,reports=maven_test('LoggerTest#idempotentDelivery','dedup-restored-green')
if code: raise RuntimeError('Original idempotency test is not green')
results[-1]['restored']=reports
(OUT/'summary.json').write_text(json.dumps(results,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps(results,ensure_ascii=False,indent=2))

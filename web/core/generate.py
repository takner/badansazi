"""Build bindings for the Room subset used here. Never translate SQL or domain logic."""
import json
import re
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path('../../core')
data = root / 'data/src/main'
src = data / 'kotlin/tech/levian/body/data'
out = Path('build/bridge/main')
out.mkdir(parents=True, exist_ok=True)
tests = out.parent / 'test'
tests.mkdir(exist_ok=True)
for folder in (out, tests):
    for old in folder.glob('*.kt'):
        old.unlink()


def quote(text):
    return json.dumps(text, ensure_ascii=False).replace('$', '\\$')


(out / 'LoadEntry.kt').write_text(Path('../../app/src/main/kotlin/tech/levian/body/ui/format/LoadEntry.kt').read_text())
assets = data / 'assets'
payloads = [*sorted(assets.glob('*.json')), assets/'media/manifest.json']
media = [p.name for p in sorted((assets/'media').iterdir())]
equipment = [v.text for v in ET.parse(data/'res/values/strings.xml').findall('.//string-array[@name="equipment_names"]/item')]
machines = [v.text for v in ET.parse(data/'res/values/strings.xml').findall('.//string-array[@name="machine_names"]/item')]
schema = json.loads(next((root/'data/schemas').glob('*/7.json')).read_text())['database']
entities = {e['tableName']: e for e in schema['entities']}
header = """package tech.levian.body.data
import tech.levian.body.model.*
import kotlinx.coroutines.flow.Flow
"""
with (out/'Packaged.kt').open('w') as f:
    print(header, file=f)
    print('internal val resources = mapOf(', file=f)
    program = Path('../program')
    for key, path in [('places', 'places.json'), ('lifts', 'lifts.json'), ('sources', 'media/manifest.json')]:
        print(quote(key), 'to', quote((program / path).read_text()), ',', file=f)
    for asset in payloads:
        print(quote(str(asset.relative_to(assets))), 'to', quote(asset.read_text()), ',', file=f)
    print(')', file=f)
    print('internal val mediaFiles = arrayOf('+', '.join(map(quote,media))+')', file=f)
    print('internal val equipmentNames = arrayOf('+', '.join(map(quote,equipment))+')', file=f)
    print('internal val machineNames = arrayOf('+', '.join(map(quote,machines))+')', file=f)
    print('internal val schema = listOf(', file=f)
    for table, entity in entities.items():
        statements = [entity['createSql']] + [index['createSql'] for index in entity.get('indices', [])]
        ddl = ';'.join(statements).replace('${TABLE_NAME}', table)
        print('Table('+quote(table)+', '+quote(ddl)+', listOf('+
              ','.join(map(quote,entity['primaryKey']['columnNames']))+'), '+str(entity['primaryKey']['autoGenerate']).lower()+'),', file=f)
    print(')', file=f)

rows = '\n'.join((src/(file+'.kt')).read_text() for file in ('Rows','DayStorage','ProgressStorage','BackupSchema'))
models = {name: re.findall(r'val (\w+): (\w+\??)', fields)
          for name, fields in re.findall(r'internal (?:data )?class (\w+)\((.*?)\)(?=\s*(?:\{|\n|$))',rows,re.S)}


def decode(t,i=0):
    base=t.rstrip('?')
    expr={'Int':f'r.getInt({i})','Long':f'r.getLong({i})','String':f'r.getString({i})',
          'Boolean':f'(r.getInt({i}) != 0)','ByteArray':f'r.getBlob({i})'}.get(base, f'{base}.valueOf(r.getString({i}))')
    return f'if (r.isNull({i})) null else {expr}' if t.endswith('?') else expr


def method(kind,query,signature,params,result):
    if kind == 'Query':
        args = re.findall(r':(\w+)',query)
        sql = quote(re.sub(r':\w+', '?', query))
        bind = 'arrayOf<Any?>('+','.join(args)+')'
        if query.startswith('DELETE'):
            call = f'db.change({sql}, {bind})'
            return call if result else '{ '+call+' }'
        item = result.removeprefix('Flow<').removeprefix('List<').rstrip('>?')
        expr = decode(item)
        if item in models:
            expr = item+'('+','.join(decode(t,i) for i,(_,t) in enumerate(models[item]))+')'
        call = f'db.read({sql}, {bind}) {{ r -> {expr} }}'
        if 'List<' not in result:
            call += '.firstOrNull()' if '?' in result else '.first()'
        return 'db.observe { '+call+' }' if result.startswith('Flow') else call
    var, table = params.split(': ')
    fields = [n for n,_ in models[table]]
    assert fields == [c['columnName'] for c in entities[table]['fields']], table
    call = f'db.write("{kind}", "{table}", arrayOf<Any?>('+','.join(var+'.'+n for n in fields)+'))'
    return call if result else '{ '+call+' }'


with (out/'Bindings.kt').open('w') as f:
    print(header, file=f)
    for dao,body in re.findall(r'interface (\w+Dao) \{(.*?)\n\}',rows,re.S):
        print(f'internal class Memory{dao}(val db: GymDatabase) : {dao} {{',file=f)
        for m in re.finditer(r'@(Query|Insert|Upsert|Update)(?:\("+(.*?)"+\))?\s+(fun \w+\((.*?)\)(?:: ([^\n]+))?)',body,re.S):
            kind,query,sig,params,result=m.groups()
            call=method(*m.groups())
            print('    override',sig, '=' if result else '', call,file=f)
        print('}',file=f)

# Run the same test bodies as suspending Node cases. Android graphics, SAF, file
# erasure and Room migration tests remain in Robolectric.
files = sorted((root/'engine/src/test').rglob('*Test.kt'))
for name in ['StartLoadTest','MuscleDayTest','SessionRecoveryTest','CatalogPlannerTest','FirstTrainingWeekTest','FoodAndReminderStorageTest',
             'FoodCatalogTest','ProgressStorageTest','BundledMediaTest']:
    files.append(next((root/'data/src/test').rglob(name+'.kt')))
with (tests/'Suite.kt').open('w') as suite:
    print("""@file:OptIn(ExperimentalJsExport::class)
import tech.levian.body.engine.*
import tech.levian.body.data.*
import kotlinx.coroutines.*

@JsExport
fun cases(sql: dynamic, test: dynamic) {
    sqlModule = sql
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
""",file=suite)
    for file in files:
        name=file.stem
        s=file.read_text()
        if name == "MuscleDayTest":
            s=s.replace("cases.parallelStream().map", "cases.map").replace("forEachOrdered", "forEach")
        if name == 'CatalogPlannerTest':
            # The golden digest is computed only on the JVM.
            s=s[:s.index('    // Captured')] + s[s.index('    private val data'):]
        if name == 'ProgressStorageTest':
            # Exercise the comparison and visibility rules using the same photo metadata.
            # The browser never writes pixels, so omit the bitmap fixture setup only.
            s=s[:s.index('    private val jpeg')]+'    fun close() { db.close() }\n'+s[s.index('    @Test fun healthDefaults'):s.index('    @Test fun threeHundred')]+'}\n'
            s=s.replace('val images = PhotoCodec.prepare(jpeg)!!', '').replace('db.openHelper.writableDatabase.writeImages(id, images)', '')
        if name == 'BundledMediaTest':
            s=s[:s.index('    @Test fun manifest')] + s[s.index('    @Test fun replacing'):]
        s=re.sub(r'^(import (?:org.junit.(?!Assert)|org.robolectric|android.graphics|java.io|java.security|androidx.room.Room|kotlinx.coroutines.runBlocking).*|@(?:RunWith|Config|GraphicsMode).*)\n', '',s,flags=re.M)
        s=s.replace('RuntimeEnvironment.getApplication()', 'android.content.Context()')
        s=re.sub(r'Room.inMemoryDatabaseBuilder\(.*?\).build\(\)', 'GymDatabase()',s)
        s=s.replace('Clock.systemUTC()', 'Clock.system(java.time.ZoneOffset.UTC)')
        s=s.replace('= runBlocking {','= kotlinx.coroutines.coroutineScope {').replace('@Before fun','suspend fun').replace('@After fun','fun')
        s=s.replace('private fun interruptedCluster','private suspend fun interruptedCluster')
        for case in re.findall(r'@Test fun (\w+)\(',s):
            setup='subject.setUp()' if 'fun setUp()' in s else ''
            close='subject.close()' if 'fun close()' in s else ''
            print(f'''    test("{name}.{case}", {{ scope.promise {{
        val subject = {name}()
        try {{ {setup}; subject.{case}(); Unit }} finally {{ {close} }}
    }} }})''',file=suite)
        (tests/file.name).write_text(s.replace('@Test fun', 'suspend fun'))
    print('}',file=suite)

(tests/'ParityTrace.kt').write_text(next((root/'data/src/test').rglob('ParityTrace.kt')).read_text())

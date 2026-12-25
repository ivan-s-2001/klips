#!/usr/bin/env python3
"""Build a no-network Gradle fixture using the actual notice script and late configurations."""
import pathlib,sys,zipfile,hashlib,json
root=pathlib.Path(sys.argv[1]);root.mkdir()
(root/'settings.gradle').write_text("rootProject.name = 'runtime-notices-fixture'\n")
for v in ('debug','release'):
    module='notice-'+v
    location=root/'repo'/'fixture'/module/'1'
    location.mkdir(parents=True)
    (location/(module+'-1.pom')).write_text(f'<project><modelVersion>4.0.0</modelVersion><groupId>fixture</groupId><artifactId>{module}</artifactId><version>1</version></project>\n')
    parts={'META-INF/LICENSE.txt':('Synthetic '+v+' source notice\n').encode(),'META-INF/NOTICE':('Synthetic '+v+' source attribution\n').encode()}
    with zipfile.ZipFile(location/(module+'-1.jar'),'w') as z:
        for name,data in parts.items():z.writestr(name,data)
    graph={'configuration':v+'RuntimeClasspath','components':[{'coordinate':'fixture:'+module+':1','notices':[{'sourcePath':module+'-1.jar/'+name,'sha256':hashlib.sha256(data).hexdigest()} for name,data in parts.items()]}],'unresolved':[],'artifactErrors':[]}
    (root/(v+'-graph.json')).write_text(json.dumps(graph))
(root/'build.gradle').write_text(r'''
import groovy.json.JsonSlurper
import java.security.MessageDigest
class FixtureAssets {
    File directory
    void srcDir(File f) { directory=f }
}
class FixtureSourceSet { final FixtureAssets assets=new FixtureAssets() }
class FixtureSourceSets {
    final Map sets=[debug:new FixtureSourceSet(),release:new FixtureSourceSet()]
    FixtureSourceSet getByName(String name) { sets[name] }
}
class FixtureAndroid { final FixtureSourceSets sourceSets=new FixtureSourceSets() }
extensions.add('android',new FixtureAndroid())
repositories { maven { url=uri('repo') } }
tasks.register('mergeDebugAssets')
tasks.register('mergeReleaseAssets')
['debug','release'].each { v ->
    tasks.register('generate'+v.capitalize()+'LintReportModel') {
        // Simulates AGP lint independently consuming a generated source-set directory.
        inputs.dir(project.layout.buildDirectory.dir('generated/runtime-notice-assets/'+v))
        doLast {
            assert project.layout.buildDirectory.file('generated/runtime-notice-assets/'+v+'/licenses/runtime/RUNTIME-NOTICE-INDEX.json').get().asFile.isFile()
            println('LINT CONSUMER PASS '+v)
        }
    }
}
assert configurations.findByName('debugRuntimeClasspath')==null
assert configurations.findByName('releaseRuntimeClasspath')==null
// Apply the exact app script BEFORE the plugin creates its late configurations.
apply from: new File(System.getenv('KLIPS_RUNTIME_NOTICE_SCRIPT'))
afterEvaluate {
    ['debug','release'].each { v ->
        def c=configurations.create(v+'RuntimeClasspath')
        c.canBeResolved=true
        c.canBeConsumed=false
        dependencies.add(c.name,'fixture:notice-'+v+':1')
    }
}
tasks.register('verifyFixture') {
    dependsOn('mergeDebugAssets','mergeReleaseAssets','generateDebugLintReportModel','generateReleaseLintReportModel')
    doLast {
        ['debug','release'].each { v ->
            def directory=project.layout.buildDirectory.dir('generated/runtime-notice-assets/'+v).get().asFile
            assert project.extensions.getByName('android').sourceSets.getByName(v).assets.directory==directory
            def noticeDir=new File(directory,'licenses/runtime')
            def index=new JsonSlurper().parse(new File(noticeDir,'RUNTIME-NOTICE-INDEX.json'))
            assert index.configuration==v+'RuntimeClasspath'
            assert index.artifacts.size()==1
            def row=index.artifacts[0]
            assert row.coordinate=='fixture:notice-'+v+':1'
            assert row.notices.size()==2
            row.notices.each { n ->
                def f=new File(directory,n.asset)
                assert f.isFile() && f.length()==n.size
                assert MessageDigest.getInstance('SHA-256').digest(f.bytes).encodeHex().toString()==n.sha256
                assert f.text.startsWith('Synthetic '+v+' source ')
            }
            println('LATE GRADLE FIXTURE PASS '+v+' classpath, merge task and exact two notice files')
        }
    }
}
''')

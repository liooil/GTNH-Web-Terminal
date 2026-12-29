'use strict';
// Compile only test code. No server process, HTTP listener, network or client launcher.
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const root = path.resolve(__dirname,'..');
const cache = process.env.GRADLE_USER_HOME || path.join(os.homedir(),'.gradle');
const gson = path.join(cache,'caches/modules-2/files-2.1/com.google.code.gson/gson/2.2.4');
const jar = fs.readdirSync(gson).map(dir=>path.join(gson,dir,'gson-2.2.4.jar')).find(fs.existsSync);
if (!jar) throw Error('Gson 2.2.4 must already exist in the Gradle cache');
const jdk = process.env.GTNH_JAVA_HOME || process.env.JAVA_HOME;
const runtime = process.argv[2] && path.resolve(process.argv[2]);
const tmp = fs.mkdtempSync(path.join(os.tmpdir(),'gtweb-check-'));
const cp = [tmp,process.env.GTWEB_CLASSES || path.join(root,'build/classes/java/main'),
  path.join(root,'build/classes/java/patchedMc'),jar];
if (runtime) cp.push(path.join(runtime,'terminal-import-8767/minecraft_server.1.7.10.jar'));
const run = (exe,args) => execFileSync(jdk ? path.join(jdk,'bin',exe) : exe,args,
  {cwd:tmp,stdio:'inherit',windowsHide:true,timeout:120000});
try {
  const classpath = cp.join(path.delimiter);
  run('javac',['-proc:none','-encoding','UTF-8','-classpath',classpath,'-d',tmp,
    path.join(__dirname,'RuntimeAssetsCheck.java'),path.join(__dirname,'MiningSoundsCheck.java')]);
  const options = ['-ea','-Djava.io.tmpdir='+tmp,'-classpath',classpath];
  run('java',[...options,'dev.liooil.gtnhwebterminal.RuntimeAssetsCheck',...(runtime?[runtime]:[])]);
  if (runtime) run('java',[...options,'-Dgtweb.minecraftAssets='+path.join(runtime,'Prism-Portable/assets'),
    'dev.liooil.gtnhwebterminal.MiningSoundsCheck']);
} finally {
  if (path.dirname(tmp)===path.resolve(os.tmpdir()) && path.basename(tmp).startsWith('gtweb-check-'))
    fs.rmSync(tmp,{recursive:true,force:true});
}

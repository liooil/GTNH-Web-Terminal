import { execFileSync } from 'node:child_process';
import { existsSync, mkdirSync, readdirSync } from 'node:fs';
import { homedir } from 'node:os';
import { delimiter, resolve } from 'node:path';
import { it } from 'vitest';

// As in terminal-paper, use the offline compileJava dependencies without launching Forge.
const local = resolve('../play/gtnh-runtime/jdk/jdk-25.0.5.1+2');
const jdk = process.env.GTNH_JAVA_HOME || (existsSync(local) ? local : process.env.JAVA_HOME);
const cache = resolve(process.env.GRADLE_USER_HOME || resolve(homedir(), '.gradle'),
  'caches/modules-2/files-2.1/com.google.code.gson/gson/2.2.4');
const gson = existsSync(cache) && readdirSync(cache).map(h => resolve(cache,h,'gson-2.2.4.jar')).find(existsSync);
const pkg = 'dev/liooil/gtnhwebterminal';
const classes = resolve('gtnh-web-terminal/build/classes/java/main');

it.skipIf(!jdk || !gson || !existsSync(resolve(classes,pkg,'ServerActions$ActionProblem.class')))(
  'enforces the server-side smeltery placement gate on a fresh observation', () => {
    const out = resolve('gtnh-web-terminal/build/smeltery-unit');
    mkdirSync(out, {recursive:true});
    const cp = [out,classes,gson].join(delimiter);
    const run = (tool,args) => execFileSync(resolve(jdk,'bin',tool),args,{cwd:out,windowsHide:true,timeout:25000});
    run('javac',['-encoding','UTF-8','-proc:none','-cp',cp,'-d',out,
      resolve('gtnh-web-terminal/src/main/java',pkg,'SmelteryFuelCheck.java'),resolve('tests/java/SmelteryFuelRegression.java')]);
    run('java',['-ea','-cp',cp,'dev.liooil.gtnhwebterminal.SmelteryFuelRegression']);
  }, 60000);

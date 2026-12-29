'use strict';
// Use the same in-memory SRG remapper, local MC stubs and isolated working directory as quest-offline.
const path = require('node:path');
const {execFileSync} = require('node:child_process');
const pack=process.env.GTWEB_PACK||path.resolve(__dirname,'../../../play/gtnh-runtime/terminal-import-8767');
const db=path.resolve(process.env.CHAPTER_DATABASE||path.join(pack,'GTIdleTrial/betterquesting/QuestDatabase.json'));
execFileSync(process.execPath,[path.join(__dirname,'quest-offline.cjs'),'--chapter',db],
  {stdio:'inherit',windowsHide:true});

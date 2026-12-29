import { mkdir, readFile, stat } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { build } from 'esbuild';

// Bundle the gtidle-3d renderer + the GTNH live adapter into the mod's static web assets.
const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');
const outDir = path.join(root, 'gtnh-web-terminal', 'src', 'main', 'resources', 'assets', 'gtnhwebterminal', 'web');
const outFile = path.join(outDir, 'terminal3d.js');
await mkdir(outDir, { recursive: true });

await build({
  entryPoints: ['./terminal/entry'],
  // WT imports only local TypeScript. Resolve inside src without probing parent directories.
  tsconfigRaw: await readFile(path.join(root, 'tsconfig.json'), 'utf8'),
  plugins: [{ name: 'wt-sources', setup(builder) {
    const source = path.join(root, 'src');
    builder.onResolve({filter: /.*/}, ({path: spec, importer}) => {
      const file = path.resolve(importer ? path.dirname(importer) : source, spec + '.ts');
      if (!spec.startsWith('.') || !file.startsWith(source + path.sep)) throw Error('Unexpected WT import ' + spec);
      return {path:file, namespace:'wt'};
    });
    builder.onLoad({filter: /.*/, namespace:'wt'}, async args => ({
      contents:await readFile(args.path, 'utf8'), loader:'ts',
    }));
  }}],
  bundle: true,
  format: 'iife',
  platform: 'browser',
  target: 'es2022',
  minify: true,
  sourcemap: false,
  legalComments: 'none',
  outfile: outFile,
  logLevel: 'info',
});

const js = await stat(outFile);
console.log('terminal3d.js', js.size, 'bytes ->', outDir);

// Style Dictionary build for the shared design tokens. Outputs go to ./dist (git-ignored);
// the web and iOS apps wire these outputs in during Phases 3 and 4.
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const dist = join(here, 'dist').replaceAll('\\', '/') + '/';

export default {
  source: [join(here, 'tokens.json').replaceAll('\\', '/')],
  usesDtcg: true,
  log: { verbosity: 'silent' },
  platforms: {
    css: {
      transformGroup: 'css',
      prefix: 'rjp',
      buildPath: dist,
      files: [{ destination: 'tokens.css', format: 'css/variables', options: { selector: ':root' } }],
    },
    swift: {
      transformGroup: 'ios-swift',
      // Tokens are authored in px; points on iOS map 1:1, so do not scale by a root font size.
      basePxFontSize: 1,
      buildPath: dist,
      files: [{ destination: 'Tokens.swift', format: 'ios-swift/class.swift', options: { className: 'RJPTokens' } }],
    },
  },
};

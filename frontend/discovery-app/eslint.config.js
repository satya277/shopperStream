import tseslint from 'typescript-eslint';
import imports from 'eslint-plugin-import';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const root = path.dirname(fileURLToPath(import.meta.url));
const boundary = {
  meta: { type: 'problem', schema: [], messages: { outside: 'Keep imports inside Discovery. Use HTTP or the versioned cart contract across apps.' } },
  create(context) {
    function check(node) {
      if (!node) return;
      const source = node.value;
      if (typeof source !== 'string') {
        context.report({ node, messageId: 'outside' });
        return;
      }
      const relative = path.relative(root, path.resolve(path.dirname(context.filename), source));
      if (/(^|\/)(checkout-app|discovery-app)(\/|$)/.test(source) ||
        (source.startsWith('.') && (relative === '..' || relative.startsWith('..' + path.sep) || path.isAbsolute(relative))) ||
        path.isAbsolute(source) || source.startsWith('file:')) context.report({ node, messageId: 'outside' });
    }
    return {
      ImportDeclaration: n => check(n.source), ExportAllDeclaration: n => check(n.source),
      ExportNamedDeclaration: n => check(n.source), ImportExpression: n => check(n.source)
    };
  }
};

export default [
  { ignores: ['dist/**', 'coverage/**', 'node_modules/**'] },
  ...tseslint.configs.recommended,
  {
    files: ['**/*.{ts,tsx,js,mjs}'],
    plugins: { import: imports, local: { rules: { boundary } } },
    rules: {
      'import/no-absolute-path': 'error',
      'local/boundary': 'error'
    }
  }
];

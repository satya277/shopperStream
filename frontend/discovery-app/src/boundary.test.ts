// @vitest-environment node
import { ESLint } from 'eslint';
import { expect, it } from 'vitest';

it('allows a parent folder within Discovery, but rejects sibling packages, re-exports, and escaping dynamic imports', async () => {
  const eslint = new ESLint();
  const [result] = await eslint.lintText(`
    import '../cart';
    import '@shopstream/checkout-app';
    export * from '../../../checkout-app/src/cart';
    void import('../../../outside');
  `, { filePath: 'src/views/probe.ts' });
  expect(result.messages.filter(m => m.ruleId === 'local/boundary').map(m => m.line)).toEqual([3, 4, 5]);
});

import { defineConfig } from 'vitest/config'

export default defineConfig({
  test: {
    environment: 'node',
    // .tsx 是组件测试（文件内用 `// @vitest-environment jsdom` 切到 DOM 环境）
    include: ['tests/**/*.test.{ts,tsx}'],
    // 默认 5s 在并行跑满 31 个测试文件时会误杀（completion 单个用例在并行负载下
    // 偶发 5s+，单独跑约 1.7s）。放宽到 20s 只影响超时判定，不放宽断言。
    testTimeout: 20000,
  },
})

import { fileURLToPath } from 'node:url'
import { defineConfig, transformWithOxc } from 'vite'
import react from '@vitejs/plugin-react'

const UI = fileURLToPath(new URL('./src/ui', import.meta.url))

// Until every screen is ported, .jsx files compile with React and .tsx files with the app's own runtime in src/ui
// (imported as @ui/jsx-runtime, the same source tsconfig.json names).
function uiJsx() {
  return {
    name: 'harvester:ui-jsx',
    enforce: 'pre',
    async transform(code, id) {
      if (!/\.tsx(\?|$)/.test(id)) return null
      const result = await transformWithOxc(code, id, {
        lang: 'tsx',
        jsx: { runtime: 'automatic', importSource: '@ui', development: false },
      })
      return { code: result.code, map: result.map }
    },
  }
}

// The build lands in Spring Boot's static resources, so the jar serves the app.
export default defineConfig({
  plugins: [uiJsx(), react({ include: /\.jsx$/ })],
  oxc: { exclude: /\.tsx$/ },
  resolve: { alias: [{ find: /^@ui\/(.*)$/, replacement: `${UI}/$1` }] },
  build: {
    outDir: '../target/classes/static',
    emptyOutDir: true,
  },
  server: {
    proxy: {
      '/api': 'http://localhost:8080',
      '/login': 'http://localhost:8080',
      '/logout': 'http://localhost:8080',
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/setupTests.js'],
    // scripts/test-summary reads this file next to Surefire's reports.
    reporters: ['default', 'junit'],
    outputFile: { junit: '../target/vitest-reports/junit.xml' },
  },
})

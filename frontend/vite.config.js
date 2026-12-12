import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vite'

const UI = fileURLToPath(new URL('./src/ui', import.meta.url))

// The build lands in Spring Boot's static resources, so the jar serves the app.
export default defineConfig({
  // JSX builds DOM nodes with the app's own runtime in src/ui (imported as @ui/jsx-runtime, as tsconfig.json
  // says). The runtime has no jsx-dev-runtime, so dev and test builds use the production transform too.
  oxc: { jsx: { runtime: 'automatic', importSource: '@ui', development: false } },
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
    setupFiles: ['./src/setupTests.ts'],
    // scripts/test-summary reads this file next to Surefire's reports.
    reporters: ['default', 'junit'],
    outputFile: { junit: '../target/vitest-reports/junit.xml' },
  },
})

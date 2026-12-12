import '@testing-library/jest-dom/vitest'
import { cleanup } from '@testing-library/react'
import { afterEach } from 'vitest'
import { cleanup as cleanupUi } from './ui/testing.ts'

// Vitest runs without globals, so Testing Library cannot unmount by itself between tests: React's for the .jsx
// screens, the app's own runtime's for the .tsx ones.
afterEach(cleanup)
afterEach(cleanupUi)

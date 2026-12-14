import '@testing-library/jest-dom/vitest'
import { afterEach } from 'vitest'
import { cleanup } from './ui/testing.ts'

// Vitest runs without globals, so Testing Library cannot unmount by itself between tests.
afterEach(cleanup)

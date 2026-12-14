import { createRoot } from './ui/index.ts'
import App from './App.tsx'
import './app.css'

const root = document.getElementById('root')
if (!root) throw new Error('index.html has no #root element')
createRoot(root).render(<App />)

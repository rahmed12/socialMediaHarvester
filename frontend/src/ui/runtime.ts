// The app's own UI runtime: JSX builds descriptions of DOM (VNodes); a root turns them into real DOM and, on each
// re-render, patches the DOM it made instead of replacing it, so a focused input keeps its focus and cursor.
// Strings always become text nodes; nothing here writes HTML.

export type Key = string | number
export type Props = Record<string, unknown>
// `any` by default: a component's props are checked where the component is written and used, not here.
export type Component<P = any> = (props: P) => Child

export interface VNode {
  readonly type: string | Component
  readonly props: Props
  readonly key: Key | undefined
}

export type Child = VNode | string | number | bigint | boolean | null | undefined | readonly Child[]

export function h(type: string | Component, props: Props | null, key?: Key | null): VNode {
  return { type, props: props ?? {}, key: key ?? undefined }
}

// <>...</>: its children, with no element around them.
export function Fragment(props: { children?: Child }): Child {
  return props.children
}

const TEXT = '#text'
const EMPTY = '#empty'
const SVG_NS = 'http://www.w3.org/2000/svg'

// One mounted piece of the tree: a text node, an element, a component, or nothing (null, false, true).
class Instance {
  dom: Node | null = null
  children: Instance[] = []
  hooks: Hook[] = []
  dirty = false
  unmounted = false

  constructor(
    readonly type: string | Component,
    readonly key: string,
    readonly parent: Instance | null,
    public props: Props,
    readonly svg: boolean,
  ) {}
}

// ---- Rendering --------------------------------------------------------------------------------------------------

function describe(child: Child): VNode {
  if (child === null || child === undefined || typeof child === 'boolean') return h(EMPTY, null)
  if (typeof child === 'string' || typeof child === 'number' || typeof child === 'bigint') {
    return h(TEXT, { text: String(child) })
  }
  if (Array.isArray(child)) return h(Fragment, { children: child })
  return child as VNode
}

function slotsOf(children: unknown): readonly Child[] {
  if (children === undefined) return []
  return Array.isArray(children) ? children : [children as Child]
}

// Matches each new child to the old one with the same key (or, without a key, the same position) and type; the rest
// are mounted new, and old ones left over are unmounted. Children sharing a key are matched in order, and reported in
// development, since a key is meant to name one child.
function reconcile(parent: Instance, old: Instance[], slots: readonly Child[]): Instance[] {
  const byKey = new Map<string, Instance[]>()
  for (const instance of old) {
    const same = byKey.get(instance.key)
    if (same) same.push(instance)
    else byKey.set(instance.key, [instance])
  }
  const seen = new Set<string>()
  const next = slots.map((slot, index) => {
    const vnode = describe(slot)
    const key = vnode.key === undefined ? `#${index}` : `k:${vnode.key}`
    if (import.meta.env.DEV && seen.has(key)) {
      console.error(`Two children have the same key "${String(vnode.key)}"; give each child its own key.`)
    }
    seen.add(key)
    const previous = byKey.get(key)?.[0]
    if (previous && previous.type === vnode.type) {
      byKey.get(key)?.shift()
      update(previous, vnode)
      return previous
    }
    return create(vnode, key, parent)
  })
  for (const left of byKey.values()) for (const instance of left) unmount(instance, true)
  return next
}

function create(vnode: VNode, key: string, parent: Instance): Instance {
  const { type, props } = vnode
  // Inside <svg> elements are made in the SVG namespace; components pass that on to what they render.
  const svg = type === 'svg' || (parent.svg && parent.type !== 'foreignObject')
  const instance = new Instance(type, key, parent, props, svg)
  if (type === TEXT) {
    instance.dom = document.createTextNode(props.text as string)
  }
  else if (typeof type === 'string' && type !== EMPTY) {
    const element = svg ? document.createElementNS(SVG_NS, type) : document.createElement(type)
    instance.dom = element
    instance.children = reconcile(instance, [], slotsOf(props.children))
    arrange(instance)
    // After the children, so a <select>'s value finds its <option>.
    setProps(element, {}, props, svg)
  }
  else if (typeof type === 'function') {
    renderComponent(instance)
  }
  return instance
}

function update(instance: Instance, vnode: VNode) {
  const previous = instance.props
  instance.props = vnode.props
  if (instance.type === TEXT) {
    const text = instance.dom as Text
    if (text.data !== vnode.props.text) text.data = vnode.props.text as string
  }
  else if (typeof instance.type === 'string' && instance.type !== EMPTY) {
    instance.children = reconcile(instance, instance.children, slotsOf(vnode.props.children))
    arrange(instance)
    setProps(instance.dom as Element, previous, vnode.props, instance.svg)
  }
  else if (typeof instance.type === 'function') {
    renderComponent(instance)
  }
}

function unmount(instance: Instance, removeDom: boolean) {
  if (removeDom) for (const node of domNodes(instance)) node.parentNode?.removeChild(node)
  instance.unmounted = true
  for (const hook of instance.hooks) {
    if (hook.kind === 'effect' && hook.cleanup) hook.cleanup()
  }
  for (const child of instance.children) unmount(child, false)
}

function domNodes(instance: Instance): Node[] {
  return instance.dom ? [instance.dom] : instance.children.flatMap(domNodes)
}

// Puts an element's DOM children in the order of its instances, moving only nodes that are out of place.
function arrange(element: Instance) {
  const parent = element.dom as Node
  element.children.flatMap(domNodes).forEach((node, index) => {
    const at = parent.childNodes[index]
    if (at !== node) parent.insertBefore(node, at ?? null)
  })
}

function hostOf(instance: Instance): Instance {
  let at = instance.parent
  while (at && !at.dom) at = at.parent
  if (!at) throw new Error('A component was rendered outside a root')
  return at
}

// ---- Element properties -----------------------------------------------------------------------------------------

const ATTRIBUTE_NAMES: Record<string, string> = { className: 'class', htmlFor: 'for' }
// Attributes that load or follow a URL, and the schemes they may have: a stored `javascript:` link would run script.
const URL_ATTRIBUTES = new Set(['href', 'src', 'action', 'formaction', 'xlink:href'])
const SAFE_SCHEMES = new Set(['http', 'https', 'mailto'])
// SVG presentation attributes are written kebab-case in markup and camelCase in JSX (strokeWidth).
const SVG_KEBAB = /^(stroke|fill|font|text|dominant|clip|marker|stop)[A-Z]/

// What a controlled input was last rendered with, to put back when a change handler doesn't take the change.
const controlled = new WeakMap<Element, { value?: string; checked?: boolean }>()

function setProps(element: Element, previous: Props, next: Props, svg: boolean) {
  for (const name of Object.keys(previous)) {
    if (!(name in next)) setProp(element, name, previous[name], undefined, svg)
  }
  for (const name of Object.keys(next)) {
    if (previous[name] !== next[name] || name === 'value' || name === 'checked') {
      setProp(element, name, previous[name], next[name], svg)
    }
  }
}

function setProp(element: Element, name: string, previous: unknown, value: unknown, svg: boolean) {
  if (name === 'children' || name === 'key') return
  if (/^on[A-Z]/.test(name)) {
    setHandler(element, EVENT_NAMES[name] ?? name.slice(2).toLowerCase(), value as EventHandler | undefined)
    return
  }
  // A lowercase onclick would be an inline script attribute, which this runtime never writes.
  if (/^on/i.test(name)) return
  if (name === 'value' || name === 'checked') {
    const field = element as HTMLInputElement
    const state = controlled.get(element) ?? {}
    controlled.set(element, state)
    if (name === 'value') {
      state.value = value === undefined || value === null ? undefined : String(value)
      if (state.value !== undefined && field.value !== state.value) field.value = state.value
      lastReported.set(element, field.value)
    }
    else {
      state.checked = value === undefined || value === null ? undefined : Boolean(value)
      if (state.checked !== undefined) field.checked = state.checked
    }
    return
  }
  if (name === 'style' && typeof value !== 'string') {
    setStyle(element as HTMLElement, previous, value as Record<string, unknown> | undefined)
    return
  }
  const attribute = ATTRIBUTE_NAMES[name]
    ?? (svg && SVG_KEBAB.test(name) ? name.replace(/[A-Z]/g, (upper) => `-${upper.toLowerCase()}`) : name)
  const stringly = attribute.startsWith('aria-') || attribute.startsWith('data-')
  const unsafe = URL_ATTRIBUTES.has(attribute.toLowerCase()) && typeof value === 'string' && !isSafeUrl(value)
  if (value === undefined || value === null || (value === false && !stringly) || unsafe) element.removeAttribute(attribute)
  else element.setAttribute(attribute, value === true && !stringly ? '' : String(value))
}

// A web or mail URL, or a relative one. Browsers ignore tabs, newlines and leading control characters and spaces
// when reading the scheme, so they are dropped here too before it is read.
export function isSafeUrl(url: string): boolean {
  const scheme = /^([a-z][a-z0-9+.-]*):/i.exec(url.replace(/[\t\n\r]/g, '').replace(/^[\u0000-\u0020]+/, ''))
  return !scheme || SAFE_SCHEMES.has(scheme[1].toLowerCase())
}

function setStyle(element: HTMLElement, previous: unknown, value: Record<string, unknown> | undefined) {
  const kebab = (name: string) => (name.startsWith('--') ? name : name.replace(/[A-Z]/g, (c) => `-${c.toLowerCase()}`))
  if (previous && typeof previous === 'object') {
    for (const name of Object.keys(previous)) if (!value || !(name in value)) element.style.removeProperty(kebab(name))
  }
  for (const [name, styleValue] of Object.entries(value ?? {})) {
    if (styleValue === null || styleValue === undefined) element.style.removeProperty(kebab(name))
    else element.style.setProperty(kebab(name), String(styleValue))
  }
}

// ---- Events -----------------------------------------------------------------------------------------------------

type EventHandler = (event: Event) => void

// JSX names whose DOM event isn't the name lowercased.
const EVENT_NAMES: Record<string, string> = { onDoubleClick: 'dblclick' }

const handlers = new WeakMap<Element, Map<string, EventHandler>>()
// A text field's value last passed to onChange, so `input` then `change` for the same edit reports it once.
const lastReported = new WeakMap<Element, string>()

function setHandler(element: Element, name: string, handler: EventHandler | undefined) {
  let byName = handlers.get(element)
  if (!byName) {
    byName = new Map()
    handlers.set(element, byName)
  }
  if (!handler) {
    byName.delete(name)
    return
  }
  if (!byName.has(name)) {
    // Like React, onChange on a text field fires on every edit (`input`), not only when the field loses focus.
    const types = name === 'change' && isTextField(element) ? ['input', 'change'] : [name]
    for (const type of types) element.addEventListener(type, dispatch)
  }
  byName.set(name, handler)
}

function isTextField(element: Element): boolean {
  if (element instanceof HTMLTextAreaElement) return true
  return element instanceof HTMLInputElement && !['checkbox', 'radio', 'file'].includes(element.type)
}

function dispatch(this: Element, event: Event) {
  const byName = handlers.get(this)
  if (!byName) return
  if (event.type === 'input' || event.type === 'change') {
    const onChange = byName.get('change')
    if (event.type === 'input') run(this, byName.get('input'), event)
    if (onChange && isTextField(this)) {
      const value = (this as HTMLInputElement).value
      if (lastReported.get(this) === value) return
      lastReported.set(this, value)
      run(this, onChange, event)
    }
    else if (event.type === 'change') run(this, onChange, event)
    return
  }
  run(this, byName.get(event.type), event)
}

// Runs a handler with its state changes rendered together right after, then puts a controlled input back to what
// was rendered if the handler didn't take the change.
function run(element: Element, handler: EventHandler | undefined, event: Event) {
  if (!handler) return
  batch(() => handler(event))
  const state = controlled.get(element)
  const field = element as HTMLInputElement
  if (state?.value !== undefined && field.value !== state.value) field.value = state.value
  if (state?.checked !== undefined && field.checked !== state.checked) field.checked = state.checked
}

// ---- Components, hooks and scheduling ---------------------------------------------------------------------------

type Deps = readonly unknown[] | undefined
interface StateHook {
  kind: 'state'
  value: unknown
  set: (next: unknown) => void
}
interface EffectHook {
  kind: 'effect'
  deps: Deps
  scheduled: boolean
  effect: (() => void | (() => void)) | null
  cleanup: (() => void) | undefined
}
interface MemoHook {
  kind: 'memo'
  deps: Deps
  value: unknown
}
type Hook = StateHook | EffectHook | MemoHook

let rendering: Instance | null = null
let hookIndex = 0
let batchDepth = 0
let flushQueued = false
const dirty = new Set<Instance>()
const effects: { instance: Instance; hook: EffectHook }[] = []

function renderComponent(instance: Instance) {
  const outer = rendering
  const outerIndex = hookIndex
  rendering = instance
  hookIndex = 0
  // Before it runs, so state it sets while rendering marks it dirty again and it renders once more.
  instance.dirty = false
  let output: Child
  try {
    output = (instance.type as Component)(instance.props)
  }
  finally {
    rendering = outer
    hookIndex = outerIndex
  }
  // A list (a fragment's children) is the component's children itself, so it isn't wrapped in a fragment again.
  instance.children = reconcile(instance, instance.children, Array.isArray(output) ? output : [output])
  // Queued after the children's, so a child's effects run before its parent's, as in React.
  for (const hook of instance.hooks) if (hook.kind === 'effect' && hook.effect) effects.push({ instance, hook })
}

function nextHook<H extends Hook>(make: () => H): H {
  if (!rendering) throw new Error('Hooks can only be called while a component renders')
  const hooks = rendering.hooks
  if (hookIndex === hooks.length) hooks.push(make())
  return hooks[hookIndex++] as H
}

function depsChanged(previous: Deps, next: Deps): boolean {
  return !previous || !next || previous.length !== next.length || next.some((dep, i) => !Object.is(dep, previous[i]))
}

export type SetState<T> = (next: T | ((current: T) => T)) => void

export function useState<T>(initial: T | (() => T)): [T, SetState<T>] {
  const instance = rendering
  const hook = nextHook<StateHook>(() => {
    const created: StateHook = {
      kind: 'state',
      value: typeof initial === 'function' ? (initial as () => T)() : initial,
      set: (next) => {
        const value = typeof next === 'function' ? (next as (current: unknown) => unknown)(created.value) : next
        if (Object.is(value, created.value)) return
        created.value = value
        if (instance && !instance.unmounted) schedule(instance)
      },
    }
    return created
  })
  return [hook.value as T, hook.set as SetState<T>]
}

// Runs after the DOM is updated, when deps changed (every render without deps); the cleanup it returns runs before
// the next run and on unmount.
export function useEffect(effect: () => void | (() => void), deps?: readonly unknown[]): void {
  const hook = nextHook<EffectHook>(
    () => ({ kind: 'effect', deps: undefined, scheduled: false, effect: null, cleanup: undefined }),
  )
  if (!hook.scheduled || depsChanged(hook.deps, deps)) {
    hook.scheduled = true
    hook.effect = effect
    hook.deps = deps
  }
}

// The same function across renders until deps change.
export function useCallback<F extends (...args: never[]) => unknown>(callback: F, deps: readonly unknown[]): F {
  const hook = nextHook<MemoHook>(() => ({ kind: 'memo', deps: undefined, value: undefined }))
  if (depsChanged(hook.deps, deps)) {
    hook.value = callback
    hook.deps = deps
  }
  return hook.value as F
}

function schedule(instance: Instance) {
  instance.dirty = true
  dirty.add(instance)
  if (batchDepth === 0 && !flushQueued) {
    flushQueued = true
    queueMicrotask(() => batch(() => {}))
  }
}

// Runs work whose state changes render once, together, when it ends (renders also run effects, and effects that
// change state render again before it returns).
export function batch(work: () => void): void {
  batchDepth++
  try {
    work()
  }
  finally {
    batchDepth--
    if (batchDepth === 0) flush()
  }
}

function depthOf(instance: Instance): number {
  let depth = 0
  for (let at = instance.parent; at; at = at.parent) depth++
  return depth
}

function flush() {
  flushQueued = false
  batchDepth++
  try {
    while (dirty.size > 0 || effects.length > 0) {
      const due = [...dirty].sort((a, b) => depthOf(a) - depthOf(b))
      dirty.clear()
      for (const instance of due) {
        if (!instance.dirty || instance.unmounted) continue
        renderComponent(instance)
        arrange(hostOf(instance))
      }
      for (const { instance, hook } of effects.splice(0)) {
        const effect = hook.effect
        hook.effect = null
        if (instance.unmounted || !effect) continue
        hook.cleanup?.()
        const cleanup = effect()
        hook.cleanup = typeof cleanup === 'function' ? cleanup : undefined
      }
    }
  }
  finally {
    batchDepth--
  }
}

// ---- Roots ------------------------------------------------------------------------------------------------------

export interface Root {
  render(child: Child): void
  unmount(): void
}

// Owns the DOM inside `container`: render() shows a tree there and patches it on later calls.
export function createRoot(container: Element): Root {
  const root = new Instance('#root', '#root', null, {}, false)
  root.dom = container
  return {
    render(child) {
      batch(() => {
        root.children = reconcile(root, root.children, [child])
        arrange(root)
      })
    },
    unmount() {
      batch(() => {
        for (const child of root.children) unmount(child, true)
        root.children = []
      })
    },
  }
}

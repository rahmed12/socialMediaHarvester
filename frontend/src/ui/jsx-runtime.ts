// What the compiler calls for JSX in .tsx files (tsconfig.json and vite.config.js point "@ui" here).
import { Fragment, h, type Child, type Component, type Key, type Props, type VNode } from './runtime.ts'
import type { ElementProps } from './elements.ts'

export { Fragment }

export function jsx(type: string | Component, props: Props, key?: Key): VNode {
  return h(type, props, key)
}

export { jsx as jsxs, jsx as jsxDEV }

export declare namespace JSX {
  type Element = VNode
  // A component may return text, null or a list, not only an element.
  // `any`: props are checked against each component's own signature.
  type ElementType = string | ((props: any) => Child)
  interface ElementChildrenAttribute {
    children: object
  }
  interface IntrinsicAttributes {
    key?: Key
  }
  interface IntrinsicElements extends ElementProps {}
}

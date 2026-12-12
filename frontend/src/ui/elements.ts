// The attributes and event handlers JSX accepts on each element. Add an attribute here when a screen needs one.
import type { Child, Key } from './runtime.ts'

// A handler gets the DOM event; currentTarget is the element the handler is on.
type Handler<E extends Element, Ev extends Event = Event> = (event: Ev & { currentTarget: E }) => void
// onChange and onInput fire on the field itself, so target is typed as the field: event.target.value.
type FieldHandler<E extends Element> = (event: Event & { currentTarget: E; target: E }) => void

export interface DomProps<E extends Element> {
  key?: Key
  children?: Child
  id?: string
  className?: string
  title?: string
  role?: string
  hidden?: boolean
  tabIndex?: number
  lang?: string
  style?: string | Record<string, string | number | null | undefined>
  [aria: `aria-${string}`]: string | number | boolean | null | undefined
  [data: `data-${string}`]: string | number | boolean | null | undefined
  onClick?: Handler<E, MouseEvent>
  onDoubleClick?: Handler<E, MouseEvent>
  onSubmit?: Handler<E, SubmitEvent>
  onChange?: FieldHandler<E>
  onInput?: FieldHandler<E>
  onKeyDown?: Handler<E, KeyboardEvent>
  onKeyUp?: Handler<E, KeyboardEvent>
  onFocus?: Handler<E, FocusEvent>
  onBlur?: Handler<E, FocusEvent>
  onToggle?: Handler<E>
}

interface FieldProps<E extends Element> extends DomProps<E> {
  name?: string
  disabled?: boolean
  required?: boolean
  autoFocus?: boolean
  form?: string
}

interface InputProps extends FieldProps<HTMLInputElement> {
  type?: string
  value?: string | number
  checked?: boolean
  readOnly?: boolean
  placeholder?: string
  min?: string | number
  max?: string | number
  step?: string | number
  minLength?: number
  maxLength?: number
  pattern?: string
  autoComplete?: string
  multiple?: boolean
  accept?: string
  size?: number
  list?: string
}

interface SelectProps extends FieldProps<HTMLSelectElement> {
  value?: string | number
  multiple?: boolean
  size?: number
}

interface TextAreaProps extends FieldProps<HTMLTextAreaElement> {
  value?: string
  rows?: number
  cols?: number
  readOnly?: boolean
  placeholder?: string
  maxLength?: number
}

interface ButtonProps extends FieldProps<HTMLButtonElement> {
  type?: 'button' | 'submit' | 'reset'
  value?: string
}

interface SpecificProps {
  a: DomProps<HTMLAnchorElement> & { href?: string; target?: string; rel?: string; download?: string | boolean }
  button: ButtonProps
  details: DomProps<HTMLDetailsElement> & { open?: boolean }
  fieldset: DomProps<HTMLFieldSetElement> & { disabled?: boolean; name?: string }
  form: DomProps<HTMLFormElement> & { noValidate?: boolean; method?: string; action?: string; name?: string }
  img: DomProps<HTMLImageElement> & { src?: string; alt?: string; width?: string | number; height?: string | number }
  input: InputProps
  label: DomProps<HTMLLabelElement> & { htmlFor?: string }
  meter: DomProps<HTMLMeterElement> & {
    value?: number; min?: number; max?: number; low?: number; high?: number; optimum?: number
  }
  ol: DomProps<HTMLOListElement> & { start?: number; reversed?: boolean }
  option: DomProps<HTMLOptionElement> & { value?: string | number; disabled?: boolean; label?: string }
  select: SelectProps
  td: DomProps<HTMLTableCellElement> & { colSpan?: number; rowSpan?: number; headers?: string }
  textarea: TextAreaProps
  th: DomProps<HTMLTableCellElement> & { scope?: string; colSpan?: number; rowSpan?: number; abbr?: string }
  time: DomProps<HTMLTimeElement> & { dateTime?: string }
}

// SVG attributes are many and loosely typed; camelCase presentation attributes (strokeWidth) become kebab-case.
export interface SvgProps extends DomProps<SVGElement> {
  [attribute: string]: unknown
}

type HtmlProps = {
  [K in keyof HTMLElementTagNameMap]: K extends keyof SpecificProps ? SpecificProps[K] : DomProps<HTMLElementTagNameMap[K]>
}
type SvgElementProps = { [K in Exclude<keyof SVGElementTagNameMap, keyof HTMLElementTagNameMap>]: SvgProps }

export type ElementProps = HtmlProps & SvgElementProps

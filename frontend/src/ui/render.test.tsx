import { expect, test } from 'vitest'
import { useCallback, useEffect, useState } from './index.ts'
import { fireEvent, render, screen } from './testing.ts'

test('markup in a string renders as text, never as HTML', () => {
  const name = '<img src=x onerror="alert(1)"><b>bold</b>'

  const { container } = render(<p title={name}>{name}</p>)

  expect(screen.getByText(name)).toBeInTheDocument()
  expect(container.querySelector('img')).toBeNull()
  expect(container.querySelector('b')).toBeNull()
  expect(screen.getByTitle(name)).toBeInTheDocument()
})

function Counter({ start }: { start: number }) {
  const [count, setCount] = useState(start)
  return (
    <>
      <p>Count: {count}</p>
      <button type="button" onClick={() => setCount((current) => current + 1)}>Add</button>
    </>
  )
}

test('a state update re-renders the component', () => {
  render(<Counter start={1} />)

  fireEvent.click(screen.getByRole('button', { name: 'Add' }))
  fireEvent.click(screen.getByRole('button', { name: 'Add' }))

  expect(screen.getByText('Count: 3')).toBeInTheDocument()
})

function Subscriber({ topic, log }: { topic: string; log: string[] }) {
  useEffect(() => {
    log.push(`subscribe ${topic}`)
    return () => log.push(`unsubscribe ${topic}`)
  }, [topic, log])
  return <p>{topic}</p>
}

test('an effect runs after render, and its cleanup runs before it runs again and on unmount', () => {
  const log: string[] = []
  const { rerender, unmount } = render(<Subscriber topic="brands" log={log} />)
  expect(log).toEqual(['subscribe brands'])

  rerender(<Subscriber topic="brands" log={log} />)
  expect(log).toEqual(['subscribe brands'])

  rerender(<Subscriber topic="handles" log={log} />)
  expect(log).toEqual(['subscribe brands', 'unsubscribe brands', 'subscribe handles'])

  unmount()
  expect(log).toEqual(['subscribe brands', 'unsubscribe brands', 'subscribe handles', 'unsubscribe handles'])
  expect(screen.queryByText('handles')).toBeNull()
})

test('a component removed by its parent runs its effect cleanup', () => {
  const log: string[] = []
  function Toggle() {
    const [shown, setShown] = useState(true)
    return (
      <div>
        {shown && <Subscriber topic="alerts" log={log} />}
        <button type="button" onClick={() => setShown(false)}>Hide</button>
      </div>
    )
  }
  render(<Toggle />)

  fireEvent.click(screen.getByRole('button', { name: 'Hide' }))

  expect(log).toEqual(['subscribe alerts', 'unsubscribe alerts'])
  expect(screen.queryByText('alerts')).toBeNull()
})

test('state set after an awaited call renders without any event', async () => {
  function Loader() {
    const [text, setText] = useState('Loading')
    useEffect(() => {
      Promise.resolve('Loaded').then(setText)
    }, [])
    return <p>{text}</p>
  }
  render(<Loader />)

  expect(await screen.findByText('Loaded')).toBeInTheDocument()
})

function NameForm() {
  const [name, setName] = useState('')
  const [checks, setChecks] = useState(0)
  return (
    <form aria-label="Greeting">
      {name.length > 3 && <p role="alert">Long name</p>}
      <label>
        Name
        <input value={name} onChange={(event) => setName(event.target.value)} />
      </label>
      <p>Hello {name}</p>
      <button type="button" onClick={() => setChecks(checks + 1)}>Checked {checks} times</button>
    </form>
  )
}

test('a controlled input keeps its focus and cursor while each edit re-renders around it', () => {
  render(<NameForm />)
  const input = screen.getByLabelText<HTMLInputElement>('Name')
  input.focus()

  fireEvent.input(input, { target: { value: 'Ann' } })
  fireEvent.input(input, { target: { value: 'Annabel' } })
  input.setSelectionRange(2, 2)
  fireEvent.click(screen.getByRole('button', { name: 'Checked 0 times' }))

  expect(screen.getByRole('button', { name: 'Checked 1 times' })).toBeInTheDocument()
  expect(screen.getByLabelText('Name')).toBe(input)
  expect(document.activeElement).toBe(input)
  expect(input.selectionStart).toBe(2)
  expect(screen.getByRole('alert')).toHaveTextContent('Long name')
  expect(screen.getByText('Hello Annabel')).toBeInTheDocument()
  expect(input).toHaveValue('Annabel')
})

test('onChange fires on a change event too, once per new value, as in Testing Library tests of React', () => {
  const seen: string[] = []
  render(<input aria-label="Field" onChange={(event) => seen.push(event.target.value)} />)
  const input = screen.getByLabelText('Field')

  fireEvent.input(input, { target: { value: 'a' } })
  fireEvent.change(input, { target: { value: 'a' } })
  fireEvent.change(input, { target: { value: 'ab' } })

  expect(seen).toEqual(['a', 'ab'])
})

test('a controlled input whose handler refuses the edit shows the rendered value again', () => {
  render(<input aria-label="Fixed" value="kept" onChange={() => {}} />)

  fireEvent.change(screen.getByLabelText('Fixed'), { target: { value: 'typed' } })

  expect(screen.getByLabelText('Fixed')).toHaveValue('kept')
})

test('checkboxes and selects are controlled through checked and value', () => {
  function Choices() {
    const [on, setOn] = useState(false)
    const [role, setRole] = useState('VIEWER')
    return (
      <>
        <label><input type="checkbox" checked={on} onChange={(event) => setOn(event.target.checked)} />On</label>
        <select aria-label="Role" value={role} onChange={(event) => setRole(event.target.value)}>
          {['VIEWER', 'ADMIN'].map((value) => <option key={value} value={value}>{value}</option>)}
        </select>
        <p>{`${on} ${role}`}</p>
      </>
    )
  }
  render(<Choices />)
  expect(screen.getByRole('combobox', { name: 'Role' })).toHaveValue('VIEWER')

  fireEvent.click(screen.getByRole('checkbox', { name: 'On' }))
  fireEvent.change(screen.getByRole('combobox', { name: 'Role' }), { target: { value: 'ADMIN' } })

  expect(screen.getByRole('checkbox', { name: 'On' })).toBeChecked()
  expect(screen.getByText('true ADMIN')).toBeInTheDocument()
})

function Row({ name }: { name: string }) {
  const [note, setNote] = useState('')
  return (
    <tr>
      <td>{name}</td>
      <td><input aria-label={`Note on ${name}`} value={note} onChange={(event) => setNote(event.target.value)} /></td>
    </tr>
  )
}

function Table({ names }: { names: string[] }) {
  return <table><tbody>{names.map((name) => <Row key={name} name={name} />)}</tbody></table>
}

test('keyed rows keep their DOM and state when the list is reordered, added to and shortened', () => {
  const { rerender } = render(<Table names={['Ann', 'Bob', 'Cy']} />)
  const bobRow = screen.getByRole('cell', { name: 'Bob' }).closest('tr')
  fireEvent.change(screen.getByLabelText('Note on Bob'), { target: { value: 'second' } })

  rerender(<Table names={['Cy', 'Dee', 'Bob']} />)

  expect(screen.getAllByRole('row').map((row) => row.firstChild?.textContent)).toEqual(['Cy', 'Dee', 'Bob'])
  expect(screen.getByRole('cell', { name: 'Bob' }).closest('tr')).toBe(bobRow)
  expect(screen.getByLabelText('Note on Bob')).toHaveValue('second')
  expect(screen.queryByText('Ann')).toBeNull()
})

test('a new key mounts a fresh component, with fresh state', () => {
  const { rerender } = render(<Row key="1" name="Ann" />)
  fireEvent.change(screen.getByLabelText('Note on Ann'), { target: { value: 'draft' } })

  rerender(<Row key="2" name="Ann" />)

  expect(screen.getByLabelText('Note on Ann')).toHaveValue('')
})

test('unkeyed children keep their place while conditional siblings come and go', () => {
  function Page({ error }: { error: string | null }) {
    return (
      <section>
        {error && <p role="alert">{error}</p>}
        <h1>Brands</h1>
        {['a', 'b'].length > 0 ? 'Two' : null}
      </section>
    )
  }
  const { container, rerender } = render(<Page error={null} />)
  const heading = screen.getByRole('heading')

  rerender(<Page error="Could not load" />)
  rerender(<Page error="Still failing" />)

  expect(screen.getByRole('heading')).toBe(heading)
  expect(container.querySelector('section')).toHaveTextContent('Still failingBrandsTwo')
})

test('attributes: class, for, style, aria booleans, boolean attributes, and SVG in its namespace', () => {
  const { container } = render(
    <div className="chip" style={{ backgroundColor: 'red' }}>
      <label htmlFor="when">When</label>
      <button type="button" aria-selected={false} disabled>Off</button>
      <button type="button" aria-selected disabled={false}>On</button>
      <svg viewBox="0 0 10 10"><line x1={0} x2={10} strokeWidth="2" strokeDasharray="4 4" /></svg>
    </div>,
  )

  const div = container.firstChild as HTMLElement
  expect(div).toHaveClass('chip')
  expect(div.style.backgroundColor).toBe('red')
  expect(screen.getByText('When')).toHaveAttribute('for', 'when')
  expect(screen.getByText('Off')).toHaveAttribute('aria-selected', 'false')
  expect(screen.getByText('Off')).toBeDisabled()
  expect(screen.getByText('On')).toHaveAttribute('aria-selected', 'true')
  expect(screen.getByText('On')).toBeEnabled()
  const line = container.querySelector('line') as SVGLineElement
  expect(line.namespaceURI).toBe('http://www.w3.org/2000/svg')
  expect(container.querySelector('svg')).toHaveAttribute('viewBox', '0 0 10 10')
  expect(line).toHaveAttribute('stroke-width', '2')
  expect(line).toHaveAttribute('stroke-dasharray', '4 4')
})

test('a meter shows its value against its range, with the low, high and optimum marks', () => {
  render(<meter aria-label="Quota used" value={1234} min={0} max={10000} low={7000} high={9000} optimum={0} />)

  const gauge = screen.getByRole('meter', { name: 'Quota used' }) as HTMLMeterElement
  expect(gauge.value).toBe(1234)
  expect(gauge).toHaveAttribute('min', '0')
  expect(gauge).toHaveAttribute('max', '10000')
  expect(gauge).toHaveAttribute('low', '7000')
  expect(gauge).toHaveAttribute('high', '9000')
  expect(gauge).toHaveAttribute('optimum', '0')
})

test('JSX compiles with this runtime, not React', () => {
  const element = <p>Hi</p>

  expect(element).toEqual({ type: 'p', props: { children: 'Hi' }, key: undefined })
  expect(element).not.toHaveProperty('$$typeof')
})

test('useCallback keeps the same function until a dependency changes, so effects depending on it run once', () => {
  const loads: string[] = []
  function Page({ id }: { id: string }) {
    const [, setTick] = useState(0)
    const load = useCallback(() => loads.push(id), [id])
    useEffect(() => { load() }, [load])
    return <button type="button" onClick={() => setTick((tick) => tick + 1)}>Tick</button>
  }
  const { rerender } = render(<Page id="1" />)

  fireEvent.click(screen.getByRole('button', { name: 'Tick' }))
  rerender(<Page id="2" />)

  expect(loads).toEqual(['1', '2'])
})

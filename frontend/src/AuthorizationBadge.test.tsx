import { expect, test } from 'vitest'
import AuthorizationBadge from './AuthorizationBadge.tsx'
import { render, screen } from './ui/testing.ts'

test('shows the badge of the Handle\'s latest Authorization', () => {
  render(<AuthorizationBadge handle={{ authorization: 'NEEDS_RECONNECT' }} />)

  expect(screen.getByText('Needs reconnect')).toHaveClass('chip', 'problem')
})

test('shows nothing for a Handle never authorized', () => {
  const { container } = render(<AuthorizationBadge handle={{ authorization: null }} />)

  expect(container).toBeEmptyDOMElement()
})

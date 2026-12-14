// The roles an Admin gives a user account, in the order the Users screen offers them (GLOSSARY.md).
const ROLES = ['VIEWER', 'OPERATOR', 'ADMIN'] as const

export type Role = (typeof ROLES)[number]

export { ROLES }

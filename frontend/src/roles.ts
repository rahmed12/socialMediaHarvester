// Each role can do everything the one before it can (GLOSSARY.md).
const ROLES = ['VIEWER', 'OPERATOR', 'ADMIN'] as const

export type Role = (typeof ROLES)[number]

export function canUse(role: Role, requiredRole: Role): boolean {
  return ROLES.indexOf(role) >= ROLES.indexOf(requiredRole)
}

export { ROLES }

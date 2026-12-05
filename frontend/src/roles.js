// Each role can do everything the one before it can (GLOSSARY.md).
const ROLES = ['VIEWER', 'OPERATOR', 'ADMIN']

export function canUse(role, requiredRole) {
  return ROLES.indexOf(role) >= ROLES.indexOf(requiredRole)
}

export { ROLES }

// What the signed-in user may use, as /api/me names it. The server decides which a role has and checks them on every
// request; the app only shows what the user has. PermissionMirrorTest keeps this list equal to the Java Permission
// enum, so it names every one, USE_ACTUATOR too, though no screen shows by it.
export type Permission =
  | 'READ_DATA'
  | 'WORK_ALERTS'
  | 'SEE_RATE_LIMITS'
  | 'SEE_COLLECTION_RUNS'
  | 'START_RUNS'
  | 'MANAGE_BRANDS_AND_HANDLES'
  | 'MANAGE_AUTHORIZATIONS'
  | 'MANAGE_PURGES'
  | 'MANAGE_USERS'
  | 'SEE_RAW_PAYLOADS'
  | 'USE_ACTUATOR'

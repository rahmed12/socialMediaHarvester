// The app only shows what /api/me grants; the server decides and checks every request (ADR 0016).
// PermissionMirrorTest keeps this equal to the Java enum, so USE_ACTUATOR is here though no screen uses it.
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

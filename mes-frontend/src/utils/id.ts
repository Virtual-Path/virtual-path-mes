/** Normalize numeric / string IDs coming from different backend serializers. */
export function idKey(value: unknown): string {
  return value === null || value === undefined ? '' : String(value)
}

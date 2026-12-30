/** See `crates/http-api/src/endpoints/users/model.rs`. */
export interface User {
  id: string;
  email: string;
  name: string | null;
  /** When the user was added, in ISO 8601. */
  added: string;
}

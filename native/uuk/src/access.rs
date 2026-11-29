// Author: dishanhai
// Codes are PermissionDecision ordinals. The host supplies identity and scope facts
// from the same immutable grant snapshot for the entire decision.
const GRANTED: i32 = 0;
const NO_MODULE_CONTEXT: i32 = 1;
const CLOSED_SCOPE: i32 = 3;
const MISSING_GRANT: i32 = 4;
const OUTSIDE_GRANT: i32 = 5;

#[no_mangle]
pub extern "C" fn permission_decision(
    permission: i32,
    has_issuer: bool,
    open: bool,
    trusted: bool,
    has_grant: bool,
    inside_grant: bool,
    target_is_root: bool,
    same_owner: bool,
    foreign_grant: bool,
) -> i32 {
    const MODIFY_GLOBAL_CONFIG: i32 = 2;
    const MODIFY_FOREIGN_SCOPE: i32 = 3;
    const ACCESS_INTERNAL_DIAGNOSTICS: i32 = 7;
    const MODIFY_GLOBAL_THEME: i32 = 8;
    if !has_issuer {
        return NO_MODULE_CONTEXT;
    }
    if !open {
        return CLOSED_SCOPE;
    }
    if trusted {
        return GRANTED;
    }
    if !has_grant {
        return MISSING_GRANT;
    }
    if !inside_grant {
        return OUTSIDE_GRANT;
    }
    let global = target_is_root
        && matches!(
            permission,
            MODIFY_GLOBAL_CONFIG | ACCESS_INTERNAL_DIAGNOSTICS | MODIFY_GLOBAL_THEME
        );
    if global || permission == MODIFY_FOREIGN_SCOPE || same_owner || foreign_grant {
        GRANTED
    } else {
        OUTSIDE_GRANT
    }
}

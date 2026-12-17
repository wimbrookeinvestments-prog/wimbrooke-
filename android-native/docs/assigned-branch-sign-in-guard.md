# Native Android assigned-branch sign-in guard

## Change
- Non-administrator staff sign-in now requires a nonblank assigned branch from the authenticated staff profile.
- The app loads POS state using that assigned branch only.
- If the profile has no assigned branch, sign-in/workspace preparation reports a clear message asking an administrator to assign the branch.
- Cashiers and managers still do not get a branch selector.

## Safety
- No branch is guessed or selected on behalf of the user.
- No production records or endpoints are modified.
- Administrator sign-in and administrator branch selection are unchanged.

## Verification status
- Source-level replacement checked against the expected workspace setup block.
- No APK build, compilation, emulator/device test, or production API call was performed.

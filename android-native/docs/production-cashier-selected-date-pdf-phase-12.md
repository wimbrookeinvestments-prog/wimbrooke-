# Native cashier selected-date PDF export — phase 12

- Added a date picker to Cashier Transaction PDFs.
- Cashier can choose a past or current calendar day; future dates are disabled.
- A separate **SAVE SELECTED-DAY PDF** action exports only transactions whose recorded timestamps fall within that selected local calendar day.
- The generated report is headed as a selected-day cashier transaction report and its filename includes the chosen date.
- It refreshes the cashier's own server sales before filtering and saving.
- Existing daily, weekly, monthly and yearly report buttons remain available.
- Date selection and export are read-only; no sales are edited, deleted or marked paid.
- Source read-back checks passed for selected-date filtering, date picker, file-save flow and existing period choices. This is not a Gradle compile or device test.
- No APK build, production API call, live Worker/database change or deployment was performed.

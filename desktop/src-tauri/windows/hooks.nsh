; Installer hooks used by the Tauri NSIS bundle (bundle.windows.nsis.installerHooks).

; Remove the daily low-storage check so it doesn't outlive the app.
!macro NSIS_HOOK_PREUNINSTALL
  nsExec::Exec 'schtasks /Delete /TN "Declutter storage check" /F'
!macroend

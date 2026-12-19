// Hide the extra console window on Windows release builds.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

fn main() {
    // Run by Windows Task Scheduler: check free space, maybe notify, and exit without a window.
    if std::env::args().any(|a| a == "--check-storage") {
        std::process::exit(declutter_lib::check_storage());
    }
    declutter_lib::run()
}

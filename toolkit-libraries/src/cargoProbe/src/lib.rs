//! Calls what glibc has made anew since 2.28: linked with a newer glibc, each asks for that one (`hypot` 2.35, `atan2f` and
//! `acosf` 2.43, a thread 2.34).

#[no_mangle]
pub extern "C" fn cargo_probe(a: f32, b: f32) -> f32 {
    let caught = std::panic::catch_unwind(|| if a > 0.0 { std::panic::resume_unwind(Box::new(())) }).is_err();
    let turned = std::thread::spawn(move || a.atan2(b) + (a / 9.0).acos()).join().unwrap_or(0.0);
    if caught { turned + f64::from(a).hypot(f64::from(b)) as f32 } else { -1.0 }
}

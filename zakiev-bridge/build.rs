fn main() {
    println!("cargo:rerun-if-changed=assets/zakiev-bridge.ico");
    #[cfg(target_os = "windows")]
    {
        if std::env::var("CARGO_CFG_TARGET_ENV").as_deref() == Ok("msvc") {
            // Restrict Windows implicit DLL search order to System32 (anti-DLL hijacking, SEC-H2)
            println!("cargo:rustc-link-arg=/DEPENDENTLOADFLAG:0x800");
        }
        let mut res = winresource::WindowsResource::new();
        res.set_icon("assets/zakiev-bridge.ico");
        res.set("ProductName", "Zakiev Bridge");
        res.set("InternalName", "Zakiev Bridge");
        res.set("OriginalFilename", "Zakiev Bridge.exe");
        res.set("FileDescription", "Zakiev Bridge — Passerelle LAN Windows pour Zakiev Player");
        res.set("CompanyName", "Zakiev — Exanders.com");
        res.set("LegalCopyright", "Un projet Zakiev par Exanders.com (MIT)");
        if let Err(e) = res.compile() {
            println!("cargo:warning=Could not embed Windows icon resource: {e}");
        }
    }
}

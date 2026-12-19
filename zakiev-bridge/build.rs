fn main() {
    println!("cargo:rerun-if-changed=assets/zakiev-bridge.ico");
    #[cfg(target_os = "windows")]
    {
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

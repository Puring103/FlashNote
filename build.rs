fn main() {
    #[cfg(windows)]
    {
        println!("cargo:rerun-if-changed=assets/brand/flashnote.rc");
        println!("cargo:rerun-if-changed=assets/brand/flashnote.ico");
        embed_resource::compile_for(
            "assets/brand/flashnote.rc",
            ["suojian"],
            embed_resource::NONE,
        )
        .manifest_required()
        .expect("embed Windows application icon");
    }
}

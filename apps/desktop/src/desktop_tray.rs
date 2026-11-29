pub fn icon_rgba() -> Vec<u8> {
    let mut rgba = vec![0u8; 32 * 32 * 4];
    for y in 3..29 {
        for x in 3..29 {
            if !(15..=17).contains(&x) && !(15..=17).contains(&y) {
                let offset = (y * 32 + x) * 4;
                rgba[offset..offset + 4].copy_from_slice(&[35, 76, 80, 255]);
            }
        }
    }
    rgba
}

#[cfg(windows)]
pub use native::Tray;

#[cfg(windows)]
mod native {
    use super::icon_rgba;
    use anyhow::Result;

    pub struct Tray {
        pub _icon: tray_icon::TrayIcon,
        pub new: tray_icon::menu::MenuId,
        pub center: tray_icon::menu::MenuId,
        pub settings: tray_icon::menu::MenuId,
        pub quit: tray_icon::menu::MenuId,
    }
    impl Tray {
        pub fn new() -> Result<Self> {
            use tray_icon::{
                Icon, TrayIconBuilder,
                menu::{Menu, MenuItem},
            };
            let menu = Menu::new();
            let new = MenuItem::new("新建便签", true, None);
            let center = MenuItem::new("便签中心", true, None);
            let settings = MenuItem::new("设置", true, None);
            let quit = MenuItem::new("退出闪记", true, None);
            menu.append_items(&[&new, &center, &settings, &quit])?;
            let rgba = icon_rgba();
            let icon = TrayIconBuilder::new()
                .with_tooltip("闪记")
                .with_icon(Icon::from_rgba(rgba, 32, 32)?)
                .with_menu(Box::new(menu))
                .build()?;
            Ok(Self {
                _icon: icon,
                new: new.id().clone(),
                center: center.id().clone(),
                settings: settings.id().clone(),
                quit: quit.id().clone(),
            })
        }
    }
}

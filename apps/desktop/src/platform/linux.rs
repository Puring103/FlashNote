use anyhow::{Context, Result};
use gpui::Window;
use std::{
    fs,
    io::{ErrorKind, Write},
    path::{Path, PathBuf},
    process::Command,
};

pub const UI_FONT: &str = "Noto Sans CJK SC";

pub fn drag_window(window: &Window) -> Result<()> {
    window.start_window_move();
    Ok(())
}

pub fn set_pinned(window: &Window, pinned: bool) -> Result<()> {
    window
        .set_always_on_top(pinned)
        .context("当前桌面环境不支持闪记设置窗口置顶")
}

pub fn open_attachment(path: &Path) -> Result<()> {
    anyhow::ensure!(path.is_file(), "附件文件不存在或无法读取");
    open_location(path)
}

pub fn open_location(path: &Path) -> Result<()> {
    Command::new("xdg-open")
        .arg(std::path::absolute(path)?)
        .spawn()
        .context("无法使用默认应用打开路径")?;
    Ok(())
}

pub fn quiet_command(program: &str) -> Command {
    Command::new(program)
}

fn autostart_entry() -> Result<PathBuf> {
    let dirs = directories::BaseDirs::new().context("无法定位当前用户的配置目录")?;
    Ok(dirs
        .config_dir()
        .join("autostart/com.noteharbor.flashnote.desktop"))
}

pub fn start_on_login_enabled() -> bool {
    autostart_entry().is_ok_and(|path| path.is_file())
}

pub fn set_start_on_login(enabled: bool) -> Result<()> {
    let entry = autostart_entry()?;
    if !enabled {
        return match fs::remove_file(&entry) {
            Ok(()) => Ok(()),
            Err(error) if error.kind() == ErrorKind::NotFound => Ok(()),
            Err(error) => Err(error).context("无法移除登录启动配置"),
        };
    }

    let dirs = directories::BaseDirs::new().context("无法定位图标目录")?;
    let icon_dir = dirs.data_dir().join("icons/hicolor/scalable/apps");
    fs::create_dir_all(&icon_dir)?;
    let mut icon = tempfile::NamedTempFile::new_in(&icon_dir)?;
    icon.write_all(include_bytes!("../../../../assets/brand/flashnote.svg"))?;
    icon.persist(icon_dir.join("com.noteharbor.flashnote.svg"))?;

    let executable = std::env::current_exe()?;
    let executable = executable.to_str().context("程序路径不是有效的 UTF-8")?;
    anyhow::ensure!(
        !executable.contains(['\n', '\r']),
        "程序路径包含换行，无法写入登录启动配置"
    );
    // The desktop entry value is unescaped before the Exec parser reads its quotes.
    let executable = executable
        .replace('\\', "\\\\")
        .replace('"', "\\\"")
        .replace('$', "\\$")
        .replace('`', "\\`")
        .replace('\\', "\\\\")
        .replace('%', "%%");
    let directory = entry.parent().context("无法定位登录启动目录")?;
    fs::create_dir_all(directory).context("无法创建登录启动目录")?;
    let mut file = tempfile::NamedTempFile::new_in(directory)?;
    writeln!(
        file,
        "[Desktop Entry]\nType=Application\nName=FlashNote\nIcon=com.noteharbor.flashnote\nExec=\"{executable}\" --center"
    )?;
    file.persist(&entry).context("无法保存登录启动配置")?;
    Ok(())
}

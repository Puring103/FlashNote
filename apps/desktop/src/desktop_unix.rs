use crate::ui::{self, Screen, Shared};
use anyhow::{Context, Result, ensure};
use global_hotkey::{
    GlobalHotKeyEvent, GlobalHotKeyManager, HotKeyState,
    hotkey::{HotKey, Modifiers},
};
use gpui::App;
use std::sync::mpsc::{self, Receiver, Sender};

pub struct HotkeyRequest {
    pub shortcuts: [String; 2],
    pub reply: Sender<Result<(), String>>,
}

pub fn parse_shortcut(value: &str) -> Result<HotKey> {
    let (modifiers, key) = value.rsplit_once('+').context("请指定修饰键和按键")?;
    ensure!(
        modifiers.split('+').all(|part| matches!(
            part.trim().to_ascii_lowercase().as_str(),
            "ctrl" | "control" | "alt" | "shift"
        )),
        "快捷键支持 Ctrl、Alt、Shift 加字母、数字或 Space"
    );
    let key = key.trim();
    ensure!(
        key.eq_ignore_ascii_case("space")
            || key.len() == 1 && key.as_bytes()[0].is_ascii_alphanumeric(),
        "快捷键需要字母、数字或 Space"
    );
    let key: HotKey = value.parse().context("无法识别快捷键")?;
    ensure!(
        key.mods.intersects(Modifiers::CONTROL | Modifiers::ALT),
        "全局快捷键需要包含 Ctrl 或 Alt"
    );
    Ok(key)
}

pub struct Desktop {
    manager: Option<GlobalHotKeyManager>,
    registered: Vec<HotKey>,
    requests: Receiver<HotkeyRequest>,
    tray_events: Receiver<TrayAction>,
}

impl Desktop {
    pub fn start(shared: &Shared, cx: &mut App) -> Self {
        let (sender, requests) = mpsc::channel();
        let (tray_sender, tray_events) = mpsc::channel();
        start_linux_tray(tray_sender.clone(), cx);
        let manager = if cx.compositor_name() == "Wayland" {
            start_wayland_shortcuts(shared.clone(), tray_sender, cx);
            None
        } else {
            GlobalHotKeyManager::new().ok()
        };
        let mut desktop = Self {
            manager,
            registered: Vec::new(),
            requests,
            tray_events,
        };
        if desktop.manager.is_some() {
            let mut runtime = shared.borrow_mut();
            let settings = &runtime.store.settings;
            let shortcuts = [
                settings.new_shortcut.clone(),
                settings.center_shortcut.clone(),
            ];
            runtime.hotkey_requests = Some(sender);
            if let Err(error) = desktop.register(&shortcuts) {
                runtime.status = format!("无法注册全局快捷键：{error}");
            }
        }
        desktop
    }

    fn register(&mut self, shortcuts: &[String; 2]) -> Result<()> {
        let new = [
            parse_shortcut(&shortcuts[0])?,
            parse_shortcut(&shortcuts[1])?,
        ];
        ensure!(new[0] != new[1], "两个快捷键不能相同");
        let manager = self.manager.as_ref().context("全局快捷键服务不可用")?;
        let additions: Vec<_> = new
            .iter()
            .copied()
            .filter(|key| !self.registered.contains(key))
            .collect();
        let removals: Vec<_> = self
            .registered
            .iter()
            .copied()
            .filter(|key| !new.contains(key))
            .collect();
        for (index, key) in additions.iter().enumerate() {
            if let Err(error) = manager.register(*key) {
                let _ = manager.unregister_all(&additions[..index]);
                return Err(error).context("无法注册全局快捷键");
            }
        }
        manager.unregister_all(&removals)?;
        self.registered = new.into();
        Ok(())
    }

    pub fn poll(&mut self, shared: &Shared, cx: &mut App) {
        while let Ok(request) = self.requests.try_recv() {
            let _ = request.reply.send(
                self.register(&request.shortcuts)
                    .map_err(|error| format!("{error:#}")),
            );
        }
        for event in GlobalHotKeyEvent::receiver().try_iter() {
            if event.state == HotKeyState::Pressed
                && let Some(index) = self.registered.iter().position(|key| key.id() == event.id)
            {
                ui::open_shortcut(shared.clone(), index == 0, cx);
            }
        }
        for action in self.tray_events.try_iter() {
            action.dispatch(shared, cx);
        }
    }
}

#[derive(Clone, Copy)]
enum TrayAction {
    New,
    Center,
    Settings,
    Quit,
}

impl TrayAction {
    fn dispatch(self, shared: &Shared, cx: &mut App) {
        match self {
            Self::New => ui::open_new(shared.clone(), cx),
            Self::Center => ui::open(shared.clone(), Screen::Center, cx),
            Self::Settings => ui::open(shared.clone(), Screen::Settings, cx),
            Self::Quit => ui::request_quit(shared.clone(), cx),
        }
    }
}

fn start_linux_tray(sender: Sender<TrayAction>, cx: &mut App) {
    use ksni::TrayMethods as _;

    struct Tray(Sender<TrayAction>);
    impl ksni::Tray for Tray {
        fn id(&self) -> String {
            "com.noteharbor.flashnote".into()
        }
        fn title(&self) -> String {
            "闪记".into()
        }
        fn activate(&mut self, _: i32, _: i32) {
            let _ = self.0.send(TrayAction::Center);
        }
        fn icon_pixmap(&self) -> Vec<ksni::Icon> {
            let mut data = crate::desktop_tray::icon_rgba();
            for pixel in data.chunks_exact_mut(4) {
                pixel.rotate_right(1);
            }
            vec![ksni::Icon {
                width: 32,
                height: 32,
                data,
            }]
        }
        fn menu(&self) -> Vec<ksni::MenuItem<Self>> {
            [
                ("新建便签", TrayAction::New),
                ("便签中心", TrayAction::Center),
                ("设置", TrayAction::Settings),
                ("退出闪记", TrayAction::Quit),
            ]
            .into_iter()
            .map(|(label, action)| {
                ksni::menu::StandardItem {
                    label: label.into(),
                    activate: Box::new(move |tray: &mut Self| {
                        let _ = tray.0.send(action);
                    }),
                    ..Default::default()
                }
                .into()
            })
            .collect()
        }
    }

    cx.spawn(async move |cx| {
        if let Ok(handle) = Tray(sender).spawn().await {
            let _ = cx.update(|app| app.set_quit_on_last_window_closed(false));
            let _handle = handle;
            std::future::pending::<()>().await;
        }
    })
    .detach();
}

fn start_wayland_shortcuts(shared: Shared, events: Sender<TrayAction>, cx: &mut App) {
    use ashpd::desktop::global_shortcuts::{GlobalShortcuts, NewShortcut};
    use futures_lite::{StreamExt, future};

    let (configure, requests) = async_channel::bounded(1);
    cx.spawn(async move |cx| {
        let registered = async {
            let portal = GlobalShortcuts::new().await?;
            let session = portal.create_session().await?;
            let session_path: String = serde_json::from_value(serde_json::to_value(&session)?)?;
            let shortcuts = [
                NewShortcut::new("new-note", "新建闪记便签"),
                NewShortcut::new("note-center", "打开闪记便签中心"),
            ];
            let mut activated = std::pin::pin!(portal.receive_activated().await?);
            portal
                .bind_shortcuts(&session, &shortcuts, None)
                .await?
                .response()?;
            cx.update(|app| {
                shared.borrow_mut().configure_portal_shortcuts = Some(configure);
                app.refresh_windows();
            })?;

            loop {
                let action = future::race(async { Some(Ok(activated.next().await?)) }, async {
                    requests.recv().await.ok().map(|()| Err(()))
                })
                .await;
                match action {
                    Some(Ok(event)) if event.session_handle().as_str() == session_path => {
                        let action = match event.shortcut_id() {
                            "new-note" => TrayAction::New,
                            "note-center" => TrayAction::Center,
                            _ => continue,
                        };
                        let _ = events.send(action);
                    }
                    Some(Ok(_)) => {}
                    Some(Err(())) => {
                        if let Err(error) = portal.configure_shortcuts(&session, None, None).await {
                            let _ = cx.update(|app| {
                                shared.borrow_mut().status =
                                    format!("无法打开全局快捷键设置：{error}");
                                app.refresh_windows();
                            });
                        }
                    }
                    None => break,
                }
            }
            Ok::<_, anyhow::Error>(())
        }
        .await;
        let _ = cx.update(|app| {
            let mut runtime = shared.borrow_mut();
            runtime.configure_portal_shortcuts = None;
            if let Err(error) = registered {
                runtime.status = format!("系统全局快捷键不可用：{error}");
            }
            drop(runtime);
            app.refresh_windows();
        });
    })
    .detach();
}

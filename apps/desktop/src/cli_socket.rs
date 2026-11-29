//! Same-user Unix socket transport for an open desktop vault.
use crate::cli::{Reply, Request};
use std::{
    fs::{self, DirBuilder},
    io::{self, ErrorKind, Read, Write},
    os::{
        fd::AsRawFd,
        unix::{
            fs::{DirBuilderExt, FileTypeExt, MetadataExt},
            net::{UnixListener, UnixStream},
        },
    },
    path::{Path, PathBuf},
    sync::mpsc::{self, Receiver, SyncSender},
    thread,
    time::Duration,
};

const REQUEST_LIMIT: usize = 8 * 1024 * 1024;
const REPLY_LIMIT: usize = 64 * 1024 * 1024;
const TIMEOUT: Duration = Duration::from_secs(30);
pub type Job = (Request, SyncSender<Reply>);

pub fn name(root: &Path) -> io::Result<PathBuf> {
    let root = root.canonicalize().or_else(|_| std::path::absolute(root))?;
    let uid = unsafe { libc::geteuid() };
    // Use a short absolute directory to stay within sockaddr_un limits.
    let directory = PathBuf::from(format!("/tmp/flashnote-cli-{uid}"));
    match DirBuilder::new().mode(0o700).create(&directory) {
        Ok(()) => {}
        Err(error) if error.kind() == ErrorKind::AlreadyExists => {}
        Err(error) => return Err(error),
    }
    let metadata = directory.symlink_metadata()?;
    if !metadata.is_dir() || metadata.uid() != uid || metadata.mode() & 0o077 != 0 {
        return Err(io::Error::new(
            ErrorKind::PermissionDenied,
            "闪记命令通道目录权限不正确",
        ));
    }
    let id = uuid::Uuid::new_v5(
        &uuid::Uuid::NAMESPACE_OID,
        root.as_os_str().as_encoded_bytes(),
    );
    Ok(directory.join(format!("{id}.sock")))
}

pub fn listen(root: &Path) -> io::Result<Receiver<Job>> {
    let path = name(root)?;
    // The desktop already owns the vault lock. A socket left by a prior
    // process may be removed once the kernel reports it as disconnected.
    match UnixStream::connect(&path) {
        Ok(_) => return Err(ErrorKind::AddrInUse.into()),
        Err(error) if error.kind() == ErrorKind::NotFound => {}
        Err(error)
            if error.kind() == ErrorKind::ConnectionRefused
                && path.symlink_metadata()?.file_type().is_socket() =>
        {
            fs::remove_file(&path)?
        }
        Err(error) => return Err(error),
    }
    let listener = UnixListener::bind(path)?;
    let (sender, requests) = mpsc::sync_channel(1);
    thread::Builder::new()
        .name("flashnote-cli-socket".into())
        .spawn(move || {
            for incoming in listener.incoming() {
                let Ok(mut stream) = incoming else { break };
                if exchange(&mut stream, &sender).is_err_and(|e| e.kind() == ErrorKind::BrokenPipe)
                {
                    break;
                }
            }
        })?;
    Ok(requests)
}

fn exchange(stream: &mut UnixStream, sender: &SyncSender<Job>) -> io::Result<()> {
    authenticate(stream)?;
    stream.set_read_timeout(Some(TIMEOUT))?;
    stream.set_write_timeout(Some(TIMEOUT))?;
    let request = read_json(stream, REQUEST_LIMIT)?;
    let (reply, result) = mpsc::sync_channel(1);
    sender
        .send((request, reply))
        .map_err(|_| io::Error::from(ErrorKind::BrokenPipe))?;
    let reply = result.recv_timeout(TIMEOUT).map_err(io::Error::other)?;
    let _ = write_json(stream, &reply, REPLY_LIMIT);
    Ok(())
}

pub fn call(path: &Path, request: &Request) -> io::Result<Option<Reply>> {
    let mut stream = match UnixStream::connect(path) {
        Ok(stream) => stream,
        Err(error)
            if matches!(
                error.kind(),
                ErrorKind::NotFound | ErrorKind::ConnectionRefused
            ) =>
        {
            return Ok(None);
        }
        Err(error) => return Err(error),
    };
    authenticate(&stream)?;
    stream.set_read_timeout(Some(TIMEOUT))?;
    stream.set_write_timeout(Some(TIMEOUT))?;
    write_json(&mut stream, request, REQUEST_LIMIT)?;
    read_json(&mut stream, REPLY_LIMIT).map(Some)
}

fn authenticate(stream: &UnixStream) -> io::Result<()> {
    let uid = {
        let mut credentials = libc::ucred {
            pid: 0,
            uid: 0,
            gid: 0,
        };
        let mut length = size_of::<libc::ucred>() as libc::socklen_t;
        if unsafe {
            libc::getsockopt(
                stream.as_raw_fd(),
                libc::SOL_SOCKET,
                libc::SO_PEERCRED,
                (&mut credentials as *mut libc::ucred).cast(),
                &mut length,
            )
        } != 0
        {
            return Err(io::Error::last_os_error());
        }
        credentials.uid
    };
    if uid != unsafe { libc::geteuid() } {
        return Err(io::Error::new(
            ErrorKind::PermissionDenied,
            "闪记命令通道属于其他系统用户",
        ));
    }
    Ok(())
}

fn read_json<T: serde::de::DeserializeOwned>(
    stream: &mut UnixStream,
    limit: usize,
) -> io::Result<T> {
    let mut length = [0; 4];
    stream.read_exact(&mut length)?;
    let length = u32::from_le_bytes(length) as usize;
    if length > limit {
        return Err(ErrorKind::InvalidData.into());
    }
    let mut buffer = vec![0; length];
    stream.read_exact(&mut buffer)?;
    serde_json::from_slice(&buffer).map_err(io::Error::other)
}

fn write_json<T: serde::Serialize>(
    stream: &mut UnixStream,
    message: &T,
    limit: usize,
) -> io::Result<()> {
    let buffer = serde_json::to_vec(message).map_err(io::Error::other)?;
    if buffer.len() > limit {
        return Err(io::Error::new(
            ErrorKind::InvalidData,
            "闪记命令超过大小限制",
        ));
    }
    stream.write_all(&(buffer.len() as u32).to_le_bytes())?;
    stream.write_all(&buffer)
}

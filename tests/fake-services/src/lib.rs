//! Stand-ins, on this computer, for the online services the launcher uses: Microsoft's sign-in, Xbox,
//! Minecraft's account API, Mojang's downloads, Fabric and Modrinth.
//!
//! The tests and the browser preview use them to go through signing in, installing and starting
//! without an account or the internet, and with failures on demand. They are strict where the real
//! services are: a code works once and only with the right PKCE verifier, and every request must
//! carry the token the step before it handed out.
//!
//! Nothing here comes from Minecraft. The "game" is a shell script in place of Java.

mod accounts;
mod claude;
mod discord;
mod files;
mod http;
pub mod modrinth;
mod shops;

use std::collections::HashMap;
use std::net::{Ipv4Addr, SocketAddr, TcpListener, TcpStream};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, Mutex, MutexGuard, PoisonError};
use std::time::Duration;

use accounts::AccountServices;
pub use accounts::Person;
use http::{Reply, Request};

/// The newest release the pretend Mojang offers.
pub const NEWEST: &str = "26.4.1";
/// The oldest version the launcher supports.
pub const OLDEST: &str = "1.21.11";
/// Too old for the launcher.
pub const TOO_OLD: &str = "1.21.10";
/// The newest stable Fabric Loader.
pub const FABRIC: &str = "0.20.1";

/// Something that goes wrong with a request.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Fault {
    /// Answer with this HTTP status.
    Status(u16),
    /// Hang up halfway through the answer.
    Cut,
    /// Send different bytes of the same length.
    Corrupt,
}

#[derive(Debug)]
struct PlannedFault {
    path: String,
    fault: Fault,
    times: usize,
}

struct Shared {
    files: HashMap<String, Vec<u8>>,
    /// What a test has added.
    more_files: Mutex<HashMap<String, Vec<u8>>>,
    modrinth: modrinth::Modrinth,
    accounts: Mutex<AccountServices>,
    shops: Mutex<shops::Shops>,
    discord: Mutex<discord::Discord>,
    base: String,
    faults: Mutex<Vec<PlannedFault>>,
    requests: Mutex<Vec<String>>,
    /// Bytes per second and connection. `None` is as fast as possible.
    pace: Mutex<Option<u64>>,
    stopped: AtomicBool,
}

/// The running services. They stop when this is dropped.
pub struct FakeServices {
    address: SocketAddr,
    shared: Arc<Shared>,
}

fn lock<T>(mutex: &Mutex<T>) -> MutexGuard<'_, T> {
    mutex.lock().unwrap_or_else(PoisonError::into_inner)
}

impl FakeServices {
    /// Start on a free port. Only apps with this `client_id` can sign in. `big_file` is the size in
    /// bytes of the largest files.
    pub fn start(client_id: &str, big_file: usize) -> Self {
        Self::start_at(0, client_id, big_file).expect("a free port")
    }

    /// Start on a certain port, so that addresses saved by the launcher stay right after a restart.
    pub fn start_at(port: u16, client_id: &str, big_file: usize) -> std::io::Result<Self> {
        let listener = TcpListener::bind((Ipv4Addr::LOCALHOST, port))?;
        let address = listener.local_addr()?;
        let shared = Arc::new(Shared {
            files: files::build(&format!("http://{address}"), big_file),
            more_files: Mutex::default(),
            modrinth: modrinth::Modrinth::new(&format!("http://{address}")),
            accounts: Mutex::new(AccountServices::new(client_id)),
            shops: Mutex::default(),
            discord: Mutex::default(),
            base: format!("http://{address}"),
            faults: Mutex::default(),
            requests: Mutex::default(),
            pace: Mutex::default(),
            stopped: AtomicBool::new(false),
        });
        let server = Arc::clone(&shared);
        std::thread::spawn(move || {
            for stream in listener.incoming() {
                if server.stopped.load(Ordering::Relaxed) {
                    break;
                }
                let server = Arc::clone(&server);
                if let Ok(stream) = stream {
                    std::thread::spawn(move || server.serve(stream));
                }
            }
        });
        Ok(Self { address, shared })
    }

    /// Address of one of the services, such as `url("/fabric/v2")`.
    pub fn url(&self, path: &str) -> String {
        format!("http://{}{path}", self.address)
    }

    /// Serve another file, or this one instead of what was there.
    pub fn put(&self, path: &str, bytes: impl Into<Vec<u8>>) {
        lock(&self.shared.more_files).insert(path.to_string(), bytes.into());
    }

    /// Who signs in from now on, without the page asking. `None` shows a page with a choice.
    pub fn sign_in_as(&self, person: Option<Person>) {
        lock(&self.shared.accounts).next_person = person;
    }

    /// Whether Mojang has approved the launcher. If not, Minecraft refuses it as the real one does.
    pub fn set_approved(&self, approved: bool) {
        lock(&self.shared.accounts).approved = approved;
    }

    /// Whether players may chat, which parents can switch off.
    pub fn set_chat(&self, allowed: bool) {
        lock(&self.shared.accounts).chat = allowed;
    }

    /// Whether Game Pass subscriptions are paid for. A lapsed one no longer includes the game.
    pub fn set_game_pass(&self, active: bool) {
        lock(&self.shared.accounts).game_pass = active;
    }

    /// Make every refresh token handed out so far worthless, as changing a password does.
    pub fn revoke_sign_ins(&self) {
        lock(&self.shared.accounts).revoke_all();
    }

    /// Every code and token handed out so far. None of them may show up in a file or a log.
    pub fn secrets(&self) -> Vec<String> {
        lock(&self.shared.accounts).secrets.clone()
    }

    /// What PayPal says from now on about every subscription: its status, how many months were paid, and how many days ago the
    /// last time was.
    pub fn set_paid(&self, status: &'static str, months: u64, days_ago: u64) {
        lock(&self.shared.shops).set(status, months, days_ago);
    }

    /// The players for whom there is a subscription at PayPal, paid or not.
    pub fn payers(&self) -> Vec<String> {
        lock(&self.shared.shops).payers()
    }

    /// Let the next `times` requests whose path contains `path` go wrong.
    pub fn fail(&self, path: &str, fault: Fault, times: usize) {
        lock(&self.shared.faults).push(PlannedFault { path: path.to_string(), fault, times });
    }

    pub fn clear_faults(&self) {
        lock(&self.shared.faults).clear();
    }

    /// Limit every connection to this many bytes per second.
    pub fn set_pace(&self, bytes_per_second: Option<u64>) {
        *lock(&self.shared.pace) = bytes_per_second;
    }

    /// Paths requested since the last call.
    pub fn take_requests(&self) -> Vec<String> {
        std::mem::take(&mut lock(&self.shared.requests))
    }

    /// Stop answering, as if the internet connection were gone.
    pub fn stop(&self) {
        self.shared.stopped.store(true, Ordering::Relaxed);
        // Wakes the listener, which then ends and closes the port.
        let _ = TcpStream::connect_timeout(&self.address, Duration::from_secs(1));
    }
}

impl Drop for FakeServices {
    fn drop(&mut self) {
        self.stop();
    }
}

impl Shared {
    fn serve(&self, mut stream: TcpStream) {
        let _ = stream.set_read_timeout(Some(Duration::from_secs(10)));
        let Some(request) = Request::read(&mut stream) else { return };
        lock(&self.requests).push(request.path.clone());
        let fault = self.fault_for(&request.path);
        let mut reply = match fault {
            Some(Fault::Status(status)) => Reply::text(status, "planned failure"),
            _ => self.answer(&request),
        };
        if fault == Some(Fault::Corrupt) {
            reply.body.iter_mut().for_each(|byte| *byte = !*byte);
        }
        let pace = *lock(&self.pace);
        reply.write(&mut stream, fault == Some(Fault::Cut), pace);
    }

    fn fault_for(&self, path: &str) -> Option<Fault> {
        let mut faults = lock(&self.faults);
        let planned = faults.iter_mut().find(|planned| planned.times > 0 && path.contains(&planned.path))?;
        planned.times -= 1;
        Some(planned.fault)
    }

    fn file(&self, path: &str) -> Option<Vec<u8>> {
        lock(&self.more_files).get(path).or_else(|| self.files.get(path)).cloned()
    }

    fn answer(&self, request: &Request) -> Reply {
        if request.method == "GET"
            && let Some(bytes) = self.file(&request.path)
        {
            return Reply::file(bytes);
        }
        if let Some(reply) = self.modrinth.answer(request) {
            return reply;
        }
        if let Some(reply) = claude::answer(request) {
            return reply;
        }
        if let Some(reply) = lock(&self.discord).answer(request) {
            return reply;
        }
        if let Some(reply) = lock(&self.shops).answer(request, &self.base) {
            return reply;
        }
        lock(&self.accounts).answer(request).unwrap_or_else(|| Reply::text(404, "not found"))
    }
}

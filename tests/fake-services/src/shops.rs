//! A pretend PayPal, where opening the page is as good as paying.

use std::time::{SystemTime, UNIX_EPOCH};

use serde_json::{Value, json};

use crate::http::{Reply, Request};

struct Subscription {
    player: String,
    back: String,
    status: &'static str,
    months: u64,
    /// Unix seconds.
    paid: Option<u64>,
}

#[derive(Default)]
pub struct Shops {
    /// Of the plans that somebody has made: `P-1`, `P-2`…
    prices: Vec<Value>,
    subscriptions: Vec<Subscription>,
}

fn now() -> u64 {
    SystemTime::now().duration_since(UNIX_EPOCH).expect("after 1970").as_secs()
}

/// As PayPal writes it.
fn date(seconds: u64) -> String {
    let (days, rest) = (seconds / 86_400 + 719_468, seconds % 86_400);
    let (era, of_era) = (days / 146_097, days % 146_097);
    let year = (of_era - of_era / 1460 + of_era / 36_524 - of_era / 146_096) / 365;
    let day = of_era - (365 * year + year / 4 - year / 100);
    let month = (5 * day + 2) / 153;
    let (d, m) = (day - (153 * month + 2) / 5 + 1, if month < 10 { month + 3 } else { month - 9 });
    let year = year + era * 400 + u64::from(m <= 2);
    format!("{year:04}-{m:02}-{d:02}T{:02}:{:02}:{:02}Z", rest / 3600, rest / 60 % 60, rest % 60)
}

impl Shops {
    /// What PayPal says from now on about every subscription: its status, how many months were paid, and how many days ago the
    /// last time was.
    pub fn set(&mut self, status: &'static str, months: u64, days_ago: u64) {
        for subscription in &mut self.subscriptions {
            subscription.status = status;
            subscription.months = months;
            subscription.paid = Some(now() - days_ago * 86_400);
        }
    }

    pub fn payers(&self) -> Vec<String> {
        self.subscriptions.iter().map(|subscription| subscription.player.clone()).collect()
    }

    pub fn answer(&mut self, request: &Request, base: &str) -> Option<Reply> {
        let path = request.path.strip_prefix("/paypal")?;
        if path == "/v1/oauth2/token" {
            return Some(Reply::json(200, &json!({ "access_token": "pretend PayPal", "expires_in": 32400 })));
        }
        if let Some(id) = path.strip_prefix("/pay/") {
            let subscription = self.find(id)?;
            (subscription.status, subscription.months, subscription.paid) = ("ACTIVE", 1, Some(now()));
            return Some(Reply::redirect(subscription.back.clone()));
        }
        if request.bearer() != Some("pretend PayPal") {
            return Some(Reply::json(401, &json!({ "name": "AUTHENTICATION_FAILURE" })));
        }
        match path {
            "/v1/catalogs/products" => return Some(Reply::json(201, &json!({ "id": "PROD-1" }))),
            "/v1/billing/plans" => {
                self.prices.push(request.json()["billing_cycles"][0]["pricing_scheme"]["fixed_price"].clone());
                let id = format!("P-{}", self.prices.len());
                return Some(Reply::json(201, &json!({ "id": id, "status": "ACTIVE" })));
            }
            _ => {}
        }
        if let Some(id) = path.strip_prefix("/v1/billing/plans/") {
            let price = self.prices.get(id.strip_prefix("P-")?.parse::<usize>().ok()?.checked_sub(1)?)?;
            let cycle = json!({ "tenure_type": "REGULAR", "pricing_scheme": { "fixed_price": price } });
            return Some(Reply::json(200, &json!({ "id": id, "status": "ACTIVE", "billing_cycles": [cycle] })));
        }
        let path = path.strip_prefix("/v1/billing/subscriptions")?;
        if path.is_empty() {
            let body = request.json();
            let text = |value: &Value| value.as_str().map(str::to_string);
            self.subscriptions.push(Subscription {
                player: text(&body["custom_id"])?,
                back: text(&body["application_context"]["return_url"])?,
                status: "APPROVAL_PENDING",
                months: 0,
                paid: None,
            });
            let id = format!("I-{}", self.subscriptions.len());
            let link = json!({ "rel": "approve", "href": format!("{base}/paypal/pay/{id}"), "method": "GET" });
            return Some(Reply::json(201, &json!({ "id": id, "status": "APPROVAL_PENDING", "links": [link] })));
        }
        let path = path.strip_prefix('/')?;
        if let Some(id) = path.strip_suffix("/cancel") {
            let subscription = self.find(id)?;
            if subscription.status != "ACTIVE" {
                return Some(Reply::json(422, &json!({ "name": "UNPROCESSABLE_ENTITY" })));
            }
            subscription.status = "CANCELLED";
            return Some(Reply::text(204, ""));
        }
        let subscription = self.find(path)?;
        let mut billing = json!({
            "outstanding_balance": { "currency_code": "USD", "value": "0.0" },
            "cycle_executions": [{ "tenure_type": "REGULAR", "sequence": 1, "cycles_completed": subscription.months }],
            "failed_payments_count": 0,
        });
        if let Some(paid) = subscription.paid {
            billing["last_payment"] =
                json!({ "amount": { "currency_code": "USD", "value": "5.0" }, "time": date(paid) });
        }
        let answer = json!({ "id": path, "status": subscription.status, "custom_id": subscription.player, "billing_info": billing });
        Some(Reply::json(200, &answer))
    }

    fn find(&mut self, id: &str) -> Option<&mut Subscription> {
        let number: usize = id.strip_prefix("I-")?.parse().ok()?;
        self.subscriptions.get_mut(number.checked_sub(1)?)
    }
}

#[cfg(test)]
mod tests {
    #[test]
    fn dates() {
        assert_eq!(super::date(1_798_194_030), "2026-12-25T10:20:30Z");
        assert_eq!(super::date(1_709_164_800), "2024-02-29T00:00:00Z");
    }
}

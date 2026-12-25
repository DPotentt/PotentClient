//! Whether a formula of a module makes sense, and what comes out of it. The game reads them the same way (`modules/Formula.java`).

use super::{Kind, pieces};

const LONGEST: usize = 2000;
const DEEPEST: usize = 40;

type Found = Result<Kind, String>;

/// `names` says what a name means that isn't one of the game's values.
pub(super) fn check(source: &str, names: &dyn Fn(&str) -> Option<Kind>) -> Found {
    if source.len() > LONGEST {
        return Err(format!("a formula is longer than {LONGEST} letters"));
    }
    let mut formula = Formula { source, at: 0, depth: 0, names };
    let kind = formula.choice()?;
    formula.skip();
    if formula.at < source.len() {
        return Err(formula.wrong("there is something after its end"));
    }
    Ok(kind)
}

/// The text, if the formula is nothing but a text in quotes.
pub(super) fn literal(source: &str) -> Option<&str> {
    source.trim().strip_prefix('\'')?.strip_suffix('\'').filter(|text| !text.contains(['\'', '\\']))
}

struct Formula<'a> {
    source: &'a str,
    at: usize,
    depth: usize,
    names: &'a dyn Fn(&str) -> Option<Kind>,
}

impl<'a> Formula<'a> {
    fn wrong(&self, why: &str) -> String {
        format!("`{}`: {why} (at letter {})", self.source, self.at)
    }

    fn rest(&self) -> &'a str {
        &self.source[self.at..]
    }

    fn skip(&mut self) {
        self.at = self.source.len() - self.rest().trim_start().len();
    }

    fn take(&mut self, sign: &str) -> bool {
        self.skip();
        let there = self.rest().starts_with(sign);
        if there {
            self.at += sign.len();
        }
        there
    }

    fn need(&mut self, sign: &str) -> Result<(), String> {
        if self.take(sign) { Ok(()) } else { Err(self.wrong(&format!("{sign} is missing"))) }
    }

    fn expect(&self, found: Kind, wanted: Kind) -> Result<(), String> {
        if found == wanted {
            return Ok(());
        }
        Err(self.wrong(&format!("there is a {} where a {} belongs", found.word(), wanted.word())))
    }

    fn deeper(&mut self, inside: impl FnOnce(&mut Self) -> Found) -> Found {
        self.depth += 1;
        if self.depth > DEEPEST {
            return Err(self.wrong("too much inside of each other"));
        }
        let found = inside(self);
        self.depth -= 1;
        found
    }

    fn choice(&mut self) -> Found {
        self.deeper(|formula| {
            let first = formula.either()?;
            if !formula.take("?") {
                return Ok(first);
            }
            formula.expect(first, Kind::Bool)?;
            let yes = formula.choice()?;
            formula.need(":")?;
            let no = formula.choice()?;
            formula.expect(no, yes)?;
            Ok(yes)
        })
    }

    fn joined(&mut self, sign: &str, part: fn(&mut Self) -> Found) -> Found {
        let first = part(self)?;
        while self.take(sign) {
            self.expect(first, Kind::Bool)?;
            let next = part(self)?;
            self.expect(next, Kind::Bool)?;
        }
        Ok(first)
    }

    fn either(&mut self) -> Found {
        self.joined("||", Self::both)
    }

    fn both(&mut self) -> Found {
        self.joined("&&", Self::compared)
    }

    fn compared(&mut self) -> Found {
        let first = self.sum()?;
        let same = self.take("==") || self.take("!=");
        if !same && !["<=", ">=", "<", ">"].iter().any(|sign| self.take(sign)) {
            return Ok(first);
        }
        let second = self.sum()?;
        if !same {
            self.expect(first, Kind::Number)?;
        }
        self.expect(second, first)?;
        Ok(Kind::Bool)
    }

    fn sum(&mut self) -> Found {
        let mut left = self.product()?;
        loop {
            let plus = self.take("+");
            if !plus && !self.take("-") {
                return Ok(left);
            }
            let right = self.product()?;
            if plus && (left == Kind::Text || right == Kind::Text) {
                left = Kind::Text;
            } else {
                self.expect(left, Kind::Number)?;
                self.expect(right, Kind::Number)?;
            }
        }
    }

    fn product(&mut self) -> Found {
        let left = self.signed()?;
        while ["*", "/", "%"].iter().any(|sign| self.take(sign)) {
            self.expect(left, Kind::Number)?;
            let right = self.signed()?;
            self.expect(right, Kind::Number)?;
        }
        Ok(left)
    }

    fn signed(&mut self) -> Found {
        self.skip();
        let wanted = if self.take("-") {
            Kind::Number
        } else if self.rest().starts_with('!') && !self.rest().starts_with("!=") {
            self.at += 1;
            Kind::Bool
        } else {
            return self.single();
        };
        let found = self.deeper(Self::signed)?;
        self.expect(found, wanted)?;
        Ok(wanted)
    }

    fn while_it_is(&mut self, right: impl Fn(char) -> bool) -> &'a str {
        let rest = self.rest();
        let word = &rest[..rest.find(|letter| !right(letter)).unwrap_or(rest.len())];
        self.at += word.len();
        word
    }

    fn single(&mut self) -> Found {
        self.skip();
        let Some(first) = self.rest().chars().next() else { return Err(self.wrong("it ends too early")) };
        if self.take("(") {
            let inside = self.choice()?;
            self.need(")")?;
            return Ok(inside);
        }
        if first == '\'' {
            return self.quoted().map(|_| Kind::Text);
        }
        if first == '#' {
            self.at += 1;
            let digits = self.while_it_is(|letter| letter.is_ascii_hexdigit());
            return if matches!(digits.len(), 6 | 8) {
                Ok(Kind::Color)
            } else {
                Err(self.wrong("a colour is #RRGGBB or #AARRGGBB"))
            };
        }
        if first.is_ascii_digit() || first == '.' {
            let number = self.while_it_is(|letter| letter.is_ascii_digit() || letter == '.');
            return number.parse::<f64>().map(|_| Kind::Number).map_err(|_| self.wrong("that isn't a number"));
        }
        let name = self.while_it_is(|letter| letter.is_ascii_alphanumeric() || letter == '_');
        match name {
            "" => Err(self.wrong("something is missing")),
            "true" | "false" => Ok(Kind::Bool),
            _ if self.take("(") => self.call(name),
            _ => (self.names)(name)
                .or_else(|| pieces().values.get(name).copied())
                .ok_or_else(|| self.wrong(&format!("nothing is called {name}"))),
        }
    }

    fn quoted(&mut self) -> Result<&'a str, String> {
        self.at += 1;
        let text = self.rest();
        let mut escaped = false;
        for (at, letter) in text.char_indices() {
            if escaped {
                escaped = false;
            } else if letter == '\\' {
                escaped = true;
            } else if letter == '\'' {
                self.at += at + 1;
                return Ok(&text[..at]);
            }
        }
        Err(self.wrong("a quote is missing"))
    }

    fn call(&mut self, name: &str) -> Found {
        let Some((result, takes)) = pieces().functions.get(name) else {
            return Err(self.wrong(&format!("there is no function {name}")));
        };
        let mut given = 0;
        if !self.take(")") {
            loop {
                self.skip();
                let from = self.at;
                let kind = self.choice()?;
                if let Some(wanted) = takes.get(given) {
                    self.expect(kind, wanted.kind())?;
                    let words = literal(&self.source[from..self.at]);
                    if wanted == "event" && !words.is_some_and(|event| pieces().events.contains(event)) {
                        return Err(self.wrong(&format!("{name} takes one of the events in quotes")));
                    }
                    if name == "key" && !words.is_some_and(super::is_key) {
                        return Err(self.wrong("there is no such key"));
                    }
                }
                given += 1;
                if !self.take(",") {
                    break;
                }
            }
            self.need(")")?;
        }
        if given != takes.len() {
            return Err(self.wrong(&format!("{name} takes {} things, not {given}", takes.len())));
        }
        Ok(*result)
    }
}

trait Wanted {
    fn kind(&self) -> Kind;
}

impl Wanted for String {
    fn kind(&self) -> Kind {
        Kind::of(self).unwrap_or(Kind::Text)
    }
}

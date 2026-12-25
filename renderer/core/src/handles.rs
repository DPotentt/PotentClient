//! What the game holds for things that live in here: a number that is never used for anything else again. So a
//! number that is out of date is an error with a clear message, never a crash or a wrong picture.

use std::marker::PhantomData;

/// The place in the table in the lower half, how often that place was used in the upper half. Never 0.
pub struct Handle<T> {
    bits: u64,
    kind: PhantomData<fn() -> T>,
}

impl<T> Handle<T> {
    pub fn from_bits(bits: u64) -> Self {
        Self { bits, kind: PhantomData }
    }

    pub fn bits(self) -> u64 {
        self.bits
    }
}

impl<T> Clone for Handle<T> {
    fn clone(&self) -> Self {
        *self
    }
}

impl<T> Copy for Handle<T> {}

/// What a table contains, for messages.
pub trait Named {
    const NAME: &'static str;
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, thiserror::Error)]
#[error("there is no {what} with the number {bits:#x} (any more)")]
pub struct UnknownHandle {
    what: &'static str,
    bits: u64,
}

struct Slot<T> {
    uses: u32,
    value: Option<T>,
}

pub struct Table<T> {
    slots: Vec<Slot<T>>,
    free: Vec<u32>,
}

impl<T> Default for Table<T> {
    fn default() -> Self {
        Self { slots: Vec::new(), free: Vec::new() }
    }
}

impl<T: Named> Table<T> {
    pub fn insert(&mut self, value: T) -> Handle<T> {
        let index = self.free.pop().unwrap_or_else(|| {
            self.slots.push(Slot { uses: 0, value: None });
            self.slots.len() as u32 - 1
        });
        let slot = &mut self.slots[index as usize];
        slot.uses += 1;
        slot.value = Some(value);
        Handle::from_bits(u64::from(slot.uses) << 32 | u64::from(index))
    }

    fn slot(&self, handle: Handle<T>) -> Option<usize> {
        let index = handle.bits as u32 as usize;
        let slot = self.slots.get(index)?;
        (u64::from(slot.uses) == handle.bits >> 32).then_some(index)
    }

    pub fn get(&self, handle: Handle<T>) -> Result<&T, UnknownHandle> {
        let value = self.slot(handle).and_then(|index| self.slots[index].value.as_ref());
        value.ok_or(UnknownHandle { what: T::NAME, bits: handle.bits })
    }

    pub fn get_mut(&mut self, handle: Handle<T>) -> Result<&mut T, UnknownHandle> {
        let value = self.slot(handle).and_then(|index| self.slots[index].value.as_mut());
        value.ok_or(UnknownHandle { what: T::NAME, bits: handle.bits })
    }

    pub fn remove(&mut self, handle: Handle<T>) -> Result<T, UnknownHandle> {
        let unknown = UnknownHandle { what: T::NAME, bits: handle.bits };
        let index = self.slot(handle).ok_or(unknown)?;
        let value = self.slots[index].value.take().ok_or(unknown)?;
        // A place that was used four billion times stays empty, so that no number comes twice.
        if self.slots[index].uses < u32::MAX {
            self.free.push(index as u32);
        }
        Ok(value)
    }

    pub fn iter_mut(&mut self) -> impl Iterator<Item = &mut T> {
        self.slots.iter_mut().filter_map(|slot| slot.value.as_mut())
    }

    pub fn len(&self) -> usize {
        self.slots.len() - self.free.len()
    }

    pub fn is_empty(&self) -> bool {
        self.len() == 0
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    impl Named for &'static str {
        const NAME: &'static str = "word";
    }

    #[test]
    fn a_number_is_never_used_twice() {
        let mut table = Table::default();
        let first = table.insert("first");
        let second = table.insert("second");
        assert_eq!(table.get(first), Ok(&"first"));
        assert_eq!(table.remove(first), Ok("first"));
        let third = table.insert("third");
        assert_ne!(first.bits(), third.bits());
        assert_eq!(first.bits() as u32, third.bits() as u32);
        assert!(table.get(first).is_err());
        assert!(table.remove(first).is_err());
        assert_eq!(table.get(second), Ok(&"second"));
        assert_eq!(table.get(third), Ok(&"third"));
        assert_eq!(table.len(), 2);
        let message = table.get(Handle::from_bits(0)).unwrap_err().to_string();
        assert_eq!(message, "there is no word with the number 0x0 (any more)");
    }
}

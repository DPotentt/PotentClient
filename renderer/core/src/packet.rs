//! Reads what the Java side has written: numbers, texts and blocks of data, one after the other, each starting at
//! a multiple of four bytes. The writing side is `PacketWriter.java`.

#[derive(Debug, Clone, PartialEq, Eq, thiserror::Error)]
pub enum PacketError {
    #[error("the data ends too early")]
    TooShort,
    #[error("a text isn't UTF-8")]
    BadText,
    #[error("the data has the format {found}, but this renderer reads the format {wanted}")]
    OtherFormat { found: u32, wanted: u32 },
    #[error("{what} has the unknown value {value}")]
    UnknownValue { what: &'static str, value: u32 },
}

pub struct Packet<'a> {
    rest: &'a [u8],
}

impl<'a> Packet<'a> {
    pub fn new(data: &'a [u8]) -> Self {
        Self { rest: data }
    }

    fn take(&mut self, bytes: usize) -> Result<&'a [u8], PacketError> {
        let (now, rest) = self.rest.split_at_checked(bytes).ok_or(PacketError::TooShort)?;
        self.rest = rest;
        Ok(now)
    }

    pub fn number(&mut self) -> Result<u32, PacketError> {
        let bytes = self.take(4)?;
        Ok(u32::from_ne_bytes([bytes[0], bytes[1], bytes[2], bytes[3]]))
    }

    pub fn signed(&mut self) -> Result<i32, PacketError> {
        Ok(self.number()? as i32)
    }

    pub fn decimal(&mut self) -> Result<f32, PacketError> {
        Ok(f32::from_bits(self.number()?))
    }

    pub fn flag(&mut self, what: &'static str) -> Result<bool, PacketError> {
        match self.number()? {
            0 => Ok(false),
            1 => Ok(true),
            value => Err(PacketError::UnknownValue { what, value }),
        }
    }

    /// One of the constants of an enum of the game, which travels as its position.
    pub fn one_of<T: Copy>(&mut self, what: &'static str, values: &[T]) -> Result<T, PacketError> {
        let value = self.number()?;
        values.get(value as usize).copied().ok_or(PacketError::UnknownValue { what, value })
    }

    /// The same, where -1 means that there is none.
    pub fn maybe_one_of<T: Copy>(&mut self, what: &'static str, values: &[T]) -> Result<Option<T>, PacketError> {
        match self.number()? {
            u32::MAX => Ok(None),
            value => match values.get(value as usize) {
                Some(found) => Ok(Some(*found)),
                None => Err(PacketError::UnknownValue { what, value }),
            },
        }
    }

    pub fn data(&mut self) -> Result<&'a [u8], PacketError> {
        let length = self.number()? as usize;
        let data = self.take(length)?;
        self.take(length.wrapping_neg() & 3)?;
        Ok(data)
    }

    pub fn text(&mut self) -> Result<&'a str, PacketError> {
        std::str::from_utf8(self.data()?).map_err(|_| PacketError::BadText)
    }

    /// Reads a list that starts with its length.
    pub fn list<T, E: From<PacketError>>(
        &mut self,
        mut read: impl FnMut(&mut Self) -> Result<T, E>,
    ) -> Result<Vec<T>, E> {
        let count = self.number()?;
        // Every entry takes at least four bytes, so a wrong number can't ask for much memory.
        if count as usize > self.rest.len() / 4 {
            return Err(PacketError::TooShort.into());
        }
        (0..count).map(|_| read(self)).collect()
    }

    pub fn is_at_end(&self) -> bool {
        self.rest.is_empty()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn numbers(numbers: &[u32]) -> Vec<u8> {
        numbers.iter().flat_map(|number| number.to_ne_bytes()).collect()
    }

    #[test]
    fn reads_what_was_written_in_order() {
        let mut data = numbers(&[7, u32::MAX, 1.5f32.to_bits(), 1, 5]);
        data.extend(b"hello\0\0\0");
        data.extend(numbers(&[2, 10, 20]));
        let mut packet = Packet::new(&data);
        assert_eq!(packet.number(), Ok(7));
        assert_eq!(packet.signed(), Ok(-1));
        assert_eq!(packet.decimal(), Ok(1.5));
        assert_eq!(packet.flag("it"), Ok(true));
        assert_eq!(packet.text(), Ok("hello"));
        assert_eq!(packet.list(Packet::number), Ok(vec![10, 20]));
        assert!(packet.is_at_end());
    }

    #[test]
    fn notices_wrong_data() {
        assert_eq!(Packet::new(&[1, 2]).number(), Err(PacketError::TooShort));
        assert_eq!(Packet::new(&numbers(&[100, 0])).data(), Err(PacketError::TooShort));
        assert_eq!(Packet::new(&numbers(&[u32::MAX, 0])).list(Packet::number), Err(PacketError::TooShort));
        assert_eq!(
            Packet::new(&numbers(&[2])).flag("a flag"),
            Err(PacketError::UnknownValue { what: "a flag", value: 2 })
        );
        assert_eq!(
            Packet::new(&numbers(&[3])).one_of("a letter", &['a', 'b', 'c']),
            Err(PacketError::UnknownValue { what: "a letter", value: 3 })
        );
        assert_eq!(Packet::new(&numbers(&[u32::MAX])).maybe_one_of("a letter", &['a']), Ok(None));
    }
}

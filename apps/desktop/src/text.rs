//! Chaîne partagée du modèle.
//!
//! Avec l'interface (`ui`), c'est le `SharedString` de GPUI, que les vues
//! affichent sans copie. Sans interface (app Android, outils), un équivalent
//! minimal, pour que le moteur et le modèle compilent sans GPUI.

#[cfg(feature = "ui")]
pub use gpui::SharedString;

#[cfg(not(feature = "ui"))]
pub use plain::SharedString;

#[cfg(not(feature = "ui"))]
mod plain {
    use std::borrow::{Borrow, Cow};
    use std::fmt;
    use std::ops::Deref;
    use std::sync::Arc;

    /// Chaîne immuable, peu coûteuse à cloner (`Arc<str>`).
    #[derive(Clone, PartialEq, Eq, PartialOrd, Ord, Hash)]
    pub struct SharedString(Arc<str>);

    impl SharedString {
        pub fn new(s: impl Into<Arc<str>>) -> Self {
            Self(s.into())
        }

        pub fn new_static(s: &'static str) -> Self {
            Self(Arc::from(s))
        }

        pub fn as_str(&self) -> &str {
            &self.0
        }
    }

    impl Default for SharedString {
        fn default() -> Self {
            Self(Arc::from(""))
        }
    }

    impl Deref for SharedString {
        type Target = str;
        fn deref(&self) -> &str {
            &self.0
        }
    }

    impl AsRef<str> for SharedString {
        fn as_ref(&self) -> &str {
            &self.0
        }
    }

    impl Borrow<str> for SharedString {
        fn borrow(&self) -> &str {
            &self.0
        }
    }

    impl fmt::Display for SharedString {
        fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
            fmt::Display::fmt(&*self.0, f)
        }
    }

    impl fmt::Debug for SharedString {
        fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
            fmt::Debug::fmt(&*self.0, f)
        }
    }

    impl From<&str> for SharedString {
        fn from(s: &str) -> Self {
            Self(Arc::from(s))
        }
    }

    impl From<String> for SharedString {
        fn from(s: String) -> Self {
            Self(Arc::from(s))
        }
    }

    impl From<&String> for SharedString {
        fn from(s: &String) -> Self {
            Self(Arc::from(s.as_str()))
        }
    }

    impl From<Cow<'_, str>> for SharedString {
        fn from(s: Cow<'_, str>) -> Self {
            Self(Arc::from(s.as_ref()))
        }
    }

    impl From<Arc<str>> for SharedString {
        fn from(s: Arc<str>) -> Self {
            Self(s)
        }
    }

    impl From<SharedString> for String {
        fn from(s: SharedString) -> Self {
            s.0.to_string()
        }
    }

    impl PartialEq<str> for SharedString {
        fn eq(&self, other: &str) -> bool {
            &*self.0 == other
        }
    }

    impl PartialEq<&str> for SharedString {
        fn eq(&self, other: &&str) -> bool {
            &*self.0 == *other
        }
    }

    impl serde::Serialize for SharedString {
        fn serialize<S: serde::Serializer>(&self, s: S) -> Result<S::Ok, S::Error> {
            s.serialize_str(&self.0)
        }
    }

    impl<'de> serde::Deserialize<'de> for SharedString {
        fn deserialize<D: serde::Deserializer<'de>>(d: D) -> Result<Self, D::Error> {
            String::deserialize(d).map(Self::from)
        }
    }
}

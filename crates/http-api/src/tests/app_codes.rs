use base64ct::{Base64UrlUnpadded, Encoding};
use blcks_raft::KeyValueStore;
use tempfile::TempDir;

use crate::app_codes::AppCodes;
use crate::constants::CODE_DURATION;

const NOW: u64 = 1_800_000_000;

/// The codes as two nodes see them that have the same data.
async fn start(directory: &TempDir) -> (AppCodes, AppCodes, KeyValueStore) {
    let cluster = super::start(directory, &[]).await.cluster;
    let pairs = KeyValueStore::new(cluster.node.clone());
    let codes = (AppCodes::new(&cluster), AppCodes::new(&cluster), pairs);
    // There is no leader at first.
    for _ in 0..100 {
        if codes.0.create("first", b"token of first", 0).await.is_ok() {
            return codes;
        }
        tokio::time::sleep(std::time::Duration::from_millis(100)).await;
    }
    panic!("there is no leader");
}

#[tokio::test]
async fn security_1_a_code_works_once_on_all_nodes() {
    let directory = TempDir::new().unwrap();
    let (codes, other, _) = start(&directory).await;
    let code = codes.create("a", b"token of a", NOW).await.unwrap();
    let second = codes.create("b", b"token of b", NOW).await.unwrap();
    assert_eq!(code.len(), "a.".len() + 43);
    assert_eq!(other.is_used("a", NOW).await.unwrap(), Some(false));
    // The entry of one code with the key of another.
    let mixed = format!("{}{}", &code[..2], &second[2..]);
    for wrong in [
        "",
        "a",
        "!",
        &code[..44],
        &code[2..],
        &format!("{}AAAA", *code),
        &mixed,
    ] {
        assert!(codes.redeem(wrong, NOW).await.unwrap().is_none(), "{wrong}");
    }
    assert_eq!(codes.is_used("a", NOW).await.unwrap(), Some(false));

    // At the same time on both.
    let (first, last) = tokio::join!(codes.redeem(&code, NOW), other.redeem(&code, NOW));
    let tokens: Vec<_> = [first, last]
        .into_iter()
        .filter_map(Result::unwrap)
        .collect();
    assert_eq!(tokens.len(), 1);
    assert_eq!(tokens[0].as_slice(), b"token of a");
    assert!(codes.redeem(&code, NOW).await.unwrap().is_none());
    assert_eq!(other.is_used("a", NOW).await.unwrap(), Some(true));
    assert_eq!(codes.is_used("b", NOW).await.unwrap(), Some(false));
    assert_eq!(codes.is_used("c", NOW).await.unwrap(), None);
}

#[tokio::test]
async fn a_code_expires_and_is_replaced_by_the_next_one() {
    let directory = TempDir::new().unwrap();
    let (codes, ..) = start(&directory).await;
    let first = codes.create("a", b"token of a", NOW).await.unwrap();
    let second = codes.create("a", b"token of a", NOW).await.unwrap();
    assert!(codes.redeem(&first, NOW).await.unwrap().is_none());
    let end = NOW + CODE_DURATION.as_secs();
    assert_eq!(codes.is_used("a", end - 1).await.unwrap(), Some(false));
    assert_eq!(codes.is_used("a", end).await.unwrap(), None);
    assert!(codes.redeem(&second, end).await.unwrap().is_none());
}

#[tokio::test]
async fn data_5_a_code_is_stored_below_its_user_without_a_readable_token() {
    let directory = TempDir::new().unwrap();
    let (codes, _, pairs) = start(&directory).await;
    let token = b"a-token-that-must-not-be-readable";
    let code = codes.create("a", token, NOW).await.unwrap();
    let key = "modules/session-authority/default/app-codes/a";
    let stored = pairs.get(key.to_string()).await.unwrap().unwrap();
    assert!(!stored.contains("readable"));
    assert!(!stored.contains(&Base64UrlUnpadded::encode_string(token)));
    assert!(!stored.contains(&code[2..]));
    let token_of_code = codes.redeem(&code, NOW).await.unwrap().unwrap();
    assert_eq!(token_of_code.as_slice(), token);
}

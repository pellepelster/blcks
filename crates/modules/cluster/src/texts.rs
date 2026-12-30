//! Why the replicated data was not changed, in all languages.

blcks_problem::texts! {
    RESERVED_KEY = "cluster.reserved_key" ("key"),
        "The key belongs to the settings, which have their own endpoints.",
        "Der Schlüssel gehört zu den Einstellungen, die eigene Endpunkte haben.";
    NO_LEADER = "cluster.no_leader",
        "Nothing was changed, because the cluster has no reachable leader.",
        "Es wurde nichts geändert, weil der Cluster keinen erreichbaren Leader hat.";
    NOT_CONFIRMED = "cluster.not_confirmed",
        "The change was not confirmed, and can still be applied later.",
        "Die Änderung wurde nicht bestätigt und kann später noch wirksam werden.";
    CHANGED_BY_OTHERS = "cluster.changed_by_others",
        "Nothing was changed, because others changed the same at this moment, please try again.",
        "Es wurde nichts geändert, weil andere gerade dasselbe geändert haben, bitte versuche es erneut.";
}

#[cfg(test)]
mod tests {
    #[test]
    fn api_3_the_texts_are_complete() {
        blcks_problem::check_texts(super::ALL, &["cluster"]);
    }
}

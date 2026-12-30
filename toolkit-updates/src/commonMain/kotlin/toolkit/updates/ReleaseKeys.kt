package toolkit.updates

/** The keys releases are signed with, by their public halves: built in here, so that no program names them, and changed here alone. */
object ReleaseKeys {
    /**
     * isycat's: the key in use, and the next one, which signs nothing until it takes the first one's place. They are changed as
     * docs/updates.md tells, with `infra/release-key.sh` of repo.isycat.com, which prints these two lines.
     */
    val ISYCAT: List<String> = listOf(
        "c1cc4d8b45b4153ebb9039b44fd5c026ae516e9f71cd8a38fe4a690922470ad89d6e60d3b7931980834b498fe91dd3b1af56f8b31595f1639e8bcd3cf397060e",
        "fa41a08a9362dfa21719d7f3c6a22cf598a2a025ffc196a0b66b5db580cdbea392bd444099f9a9ca841c3118e37f9c2846b693b61325e2fd842b358dd7cec6df",
    )
}

# blcks-syft

Reads the SBOM documents that [Syft](https://github.com/anchore/syft) writes: SPDX 2.2 and 2.3, and
CycloneDX 1.2 to 1.7, both in their JSON serialization. It also compares two documents and gives the
packages that were added, removed and changed.

The module uses kotlinx.serialization. It has no other dependency.

## How to read a document

```kotlin
val bom = SbomParser.parseCycloneDx(Path.of("sbom.json").inputStream())
bom.allComponents.mapNotNull { it.purl }

val document = SbomParser.parseSpdx(Path.of("sbom.spdx.json").inputStream())
document.packages.map { it.name to it.versionInfo }
```

Call `SbomParser.parse` where the format is not known. It gives a sealed `Sbom`:

```kotlin
when (val sbom = SbomParser.parse(text)) {
    is Sbom.Spdx -> sbom.document.packages
    is Sbom.CycloneDx -> sbom.bom.components
}
```

## How to compare two documents

```kotlin
val diff = SbomDiff.between(SbomParser.parse(older), SbomParser.parse(newer))

diff.previous.timestamp   // when the older scan was made
diff.current.timestamp    // when the newer scan was made
diff.added                // List<SbomPackage>
diff.removed              // List<SbomPackage>
diff.changed              // List<SbomPackageChange>, each with previous and current
```

A package is the same package in both snapshots when it has the same `SbomPackageIdentity`. The
identity is the package URL without its version and without its qualifiers, or the name where the
document holds no package URL.

The two snapshots can be of different formats. An SPDX document and a CycloneDX BOM of one Syft scan
give the same packages, thus their diff is empty.

### What a package of a diff holds

`SbomPackage` holds what both formats can say about a package, under one name, thus a package that
was read from an SPDX document can be compared with a package that was read from a CycloneDX BOM.
A field is `null` or empty where the document does not hold it, and the SPDX sentinels `NONE` and
`NOASSERTION` become `null`, because they say that there is no value.

| `SbomPackage` | Read from SPDX | Read from CycloneDX |
| --- | --- | --- |
| `identity` | the package URL without its version, or the name |  |
| `reference` | `SPDXID` | `bom-ref` |
| `name`, `version` | `name`, `versionInfo` | `name`, `version` |
| `purl` | `externalRefs` type `purl` | `purl` |
| `cpes` | `externalRefs` category `SECURITY` | `cpe` and the `syft:cpe23` properties |
| `kind` | `primaryPackagePurpose` | `type` |
| `supplier` | `supplier` | `supplier.name` |
| `author` | `originator`, as `name <email>` | `publisher`, `author` or `authors` |
| `licenses` | `licenseDeclared`, `licenseConcluded` | `licenses` |
| `copyright` | `copyrightText` | `copyright` |
| `description` | `description` or `summary` | `description` |
| `homepage` | `homepage` | `externalReferences` type `website` |
| `downloadLocation` | `downloadLocation` | `externalReferences` type `distribution` |
| `checksums` | `checksums` | `hashes` |

`kind` and `checksums` use one name for both formats: `SbomPackageKind` and `SbomHashAlgorithm`. SPDX
writes `SHA1` where CycloneDX writes `SHA-1`, thus the two cannot be compared before the name is made
the same.

What only one format holds is not in `SbomPackage`: the free `syft:` properties and the group of
CycloneDX, and the build dates, the file licenses and the source information of SPDX. Read the format
specific document for those.

## What the two formats hold about a package

Syft writes one scan into both formats. The two formats do not hold the same information about a
package, and this table gives what each of them has. "Syft" says whether Syft writes the field for a
`dir:` scan of a dpkg database.

| Information | SPDX 2.3 | CycloneDX 1.7 | Syft writes it |
| --- | --- | --- | --- |
| Identifier in the document | `SPDXID` | `bom-ref` | both |
| Name | `name` | `name` | both |
| Version | `versionInfo` | `version` | both |
| Group, namespace | - | `group` | neither |
| Kind of thing | `primaryPackagePurpose` (2.3 and later) | `type` (mandatory) | CycloneDX only |
| Package URL | `externalRefs` with type `purl` | `purl` | only where a cataloger finds one |
| CPE name | `externalRefs` with category `SECURITY` | `cpe` (one only) | both, SPDX holds every CPE, CycloneDX holds one and puts the others in `syft:cpe23` properties |
| Who ships it | `supplier` | `supplier` | SPDX only, and `NOASSERTION` for most packages |
| Who wrote it, the maintainer | `originator` | `publisher` | both, but not for the same packages: CycloneDX holds the maintainer for all 2206 packages of the scan, SPDX for 172 |
| Declared license | `licenseDeclared` | `licenses` | both |
| Concluded license | `licenseConcluded` | `licenses` with `acknowledgement: concluded` | SPDX only |
| License of the files | `licenseInfoFromFiles` | - | SPDX only |
| Copyright | `copyrightText` | `copyright` | SPDX only |
| Description | `summary`, `description` | `description` | neither |
| Home page | `homepage` | `externalReferences` with type `website` | neither |
| Download location | `downloadLocation` (mandatory) | `externalReferences` with type `distribution` | SPDX only, as `NOASSERTION` |
| Checksums | `checksums` | `hashes` | only for a file |
| Where the information came from | `sourceInfo` | `properties` with the prefix `syft:` | both |
| Files of the package | `CONTAINS` relationship, `hasFiles` | `components` inside the component | both |
| Dependencies | `DEPENDENCY_OF` relationship | `dependencies` list | both |
| Free name and value pairs | - | `properties` | CycloneDX only |
| Build and release dates | `builtDate`, `releaseDate`, `validUntilDate` | - | neither |
| Vulnerabilities | - | `vulnerabilities` | neither, a scanner writes them |
| When the scan was made | `creationInfo.created` | `metadata.timestamp` | both |

Two differences are important when you read a document:

* **SPDX has no place for free name and value pairs.** Syft puts what it knows into `sourceInfo` as
  one string, and into CycloneDX `properties` as pairs. The CycloneDX document of a scan therefore
  holds more about a package than the SPDX document of the same scan.
* **CycloneDX holds one CPE name, SPDX holds every one.** Syft writes the other CPE names into
  CycloneDX properties with the name `syft:cpe23`. In the scan of the test data, SPDX has 12846
  external references and CycloneDX has 2206 `cpe` fields and 10640 `syft:cpe23` properties.
* **The maintainer is in the CycloneDX document more often.** Syft writes `publisher` for every
  package, but it writes the SPDX `originator` only where it can read the maintainer as a person or
  an organization. A vulnerability scanner does not need the field, but a report about who to write
  to does.

`SbomSnapshot` uses only the name, the version and the package URL, thus a diff of the two formats of
one scan is empty even though the documents do not hold the same information.

## How the types keep a value out of a plain `String`

The two specifications put data and control values into the same field. The module keeps them apart:

* `NONE` and `NOASSERTION` are not licenses or URLs. `SpdxLicenseExpression`,
  `SpdxDownloadLocation` and `SpdxCopyrightText` are sealed types with the two sentinels as objects.
* `Person: Name (email)` is not a name. `SpdxActor` is a sealed type with `Person`, `Organization`,
  `Tool` and `NoAssertion`.
* A closed list of the specification is an `enum class`, for example `SpdxRelationshipType` and
  `CycloneDxComponentType`. A value that the list does not hold is an `SbomParseException` that names
  the field, the value and the JSON path.
* A list that the specifications add to is a sealed type with an `Other`, or a value class with
  constants: `SpdxReferenceType` and `CycloneDxExternalReferenceType`. A newer document still parses.
* `Purl`, `Cpe`, `SpdxRef`, `SpdxLicenseId`, `BomRef` and `CycloneDxSerialNumber` are value classes.
  They check their form when they are read.
* A field that changed its JSON shape between specification versions is a sealed type:
  `CycloneDxTools` (a list before 1.5, an object from 1.5), `CycloneDxLicenseChoice` (a license or an
  expression), `CycloneDxLifecycle` and `SpdxPointer` (a byte offset or a line number).

The parser accepts fields that it does not know, thus a document of a newer specification version
still parses.

## What the module does not model

These parts of CycloneDX are read but are not given a type, because blcks does not use them:
`pedigree`, `evidence`, `modelCard`, `data`, `cryptoProperties`, `releaseNotes`, `formulation`,
`declarations`, `definitions` and `annotations`. A document that holds them parses, and the fields
are dropped.

## Test data

`src/test/resources/syft` holds the documents that the tests read, as gzip:

| File | What it is |
| --- | --- |
| `syft-spdx-2.3`, `syft-cyclonedx-1.7` | One scan of a workstation: 2207 packages, 5140 files. |
| `debian13-before-*` | A Debian 13.6 container, as the image gives it: 78 packages. |
| `debian13-upgraded-*` | The same container after `apt-get update && apt-get dist-upgrade`. Two packages have a new version. |
| `debian13-changed-*` | The upgraded container after `apt-get install jq` and `apt-get purge tzdata`. Three packages are added and one is removed. |

Every document was written with `syft scan dir:/var/lib/dpkg -o spdx-json=... -o cyclonedx-json=...`
by Syft 1.51.1, thus the SPDX document and the CycloneDX document of one scan can be compared with
each other.

A scan of the package database alone gives no package URL and no license: Syft reads the
distribution of the machine from `/etc/os-release` and the license of a package from its file under
`/usr/share/doc`, and neither is below `/var/lib/dpkg`. The machines scan `dir:/` for that reason
(see the `common` role), thus these documents hold fewer fields than the documents that a machine
reports.

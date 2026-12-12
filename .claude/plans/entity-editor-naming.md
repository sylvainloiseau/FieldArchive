# Renaming plan — the entity editor (`components/entity-details/`)

Goal: make every name of the entity editor say what it holds or does, with the vocabulary of
`GLOSSARY.md`. **Pure renaming: no behaviour change.** No logic is moved, merged or fixed;
the oddities found along the way are listed in §9 and left as they are.

**Status (2026-12-08): done** — §2–§7 applied, docs updated, `tsc` and `ng build` pass; the manual UI check of §10 passed on 2026-12-08 (scratch project, every step, no console error). Deviations: the commented-out dead code in `MainPropertiesisNotEmpty` and two `// this.getEntityPropertiesDict()` comments were deleted; `TypeChip` moved to `models/type-chip.model.ts` with `ontologyNamespaceOfType()`, used by the editor and by `create-entity`, whose new chips now carry `ontologyNamespace`, so `typeChips` and `listSelectedTypes` are `TypeChip[]`; the unused first parameter of `buildMainPropertyRowsOfDisplayedEntity` is kept.

Scope: `entity-details.component.{ts,html,scss}`, the service that opens it
(`services/entity-details-dialog.service.ts`), every import/usage of those two classes, and the
documentation that names them. The data contracts with *other* dialogs (`create-entity`,
`rico-properties`, `range-selection-dialog`) and the backend DTO field names are **not** renamed
(§8).

---

## 0. Why the current names mislead (the conflations to undo)

| Current name | What it suggests | What it really is |
|---|---|---|
| `ontologyLabels` | the namespace→label map of `OntologyLabelsService` / `/ontology/labels` | the whole `GET /ontology/types` payload, keyed by namespace (types, properties, hierarchy, parameters) — the *ontology catalog* |
| `main_Properties` vs `mainProperties` | two spellings of one thing | `mainProperties` = the **configuration** (per type local name → list of property identifiers, read only); `main_Properties` = the **built rows** of the displayed entity (per type → property objects with values) |
| `entities` (on an ontology entry) | entities | the **properties** of the displayed entity in that ontology, which end up being the *other properties* |
| `selectedEntity` / `selectEntity()` / `changeSelectedEntity()` | a selection in a list | the entity displayed in the editor / re-display one from the history / navigate to another entity |
| `selectedEntityId` | the current entity | the IRI the dialog was **opened** with; it is never updated when navigating |
| `editEntity()` | open an editor | **save** the internal part of the displayed entity (`PUT /rdf/entity`) |
| `onRangeDeleted(range, …)` | deleting a range | asks for confirmation then deletes **one value** (literal or IRI) |
| `selectedRange` | — | in `onRangeSelected`: an **entity** chosen in the drop-down; in `openCreateEntityDialogForRange`: a **range type** chosen in the "Choose a type" dialog — two different things under one name |
| `rangeOptions`, `RangeOptions` | ontology ranges | the **entities** offered in the drop-down of an object property (the *range candidates*) |
| `openCreateEntityDialog()` | create an entity | opens the TypeSelectorDialog to **edit the types** of the displayed entity |
| `addAssociation()` | — | opens the PropertySelectorDialog (*Add a property*) |
| `addNewDataType()` / `addNewDataTypeAuthorized()` | adding a datatype | add an empty literal **value** / whether that is allowed |
| `extractPropertyNameFromIRI()` | property names only | the local name of **any** IRI (types too) |
| `cleanProperties()` | cleaning | attaches the ontology definitions to the properties, then builds the main properties |
| `buildEntityDetails()` | builds the entity | distributes the entity's properties into the ontology tabs |
| `property.key` | the `KeyValue.key` of the tab loop (a namespace) | the local name of the predicate |
| `stack` | — | the history of previously displayed entities (Back button) |

---

## 1. New glossary concepts (added to `GLOSSARY.md`)

Concepts the editor implements without naming them. Added under *Entities and editing*:

- **Ontology catalog** — the `GET /ontology/types` payload: per DefinedOntology namespace, its
  parameters, types, properties and class hierarchy. Not the *ontology labels*.
- **Displayed entity** — the entity currently shown in the entity editor.
- **Entity navigation history** — the entities displayed before the current one in the editor,
  for the *Back* button.
- **Name field** — the dedicated field for `rico:name` at the top of the RiC-O tab.
- **Main property row** (placeholder) — a row built from *mainProperties*, shown even before the
  entity has a value for it (an *empty main property*).
- **Range candidates** — the entities offered in the drop-down of an object property: entities
  whose type is in the property's range (or a subtype), grouped by type.
- **Linked entity** — the entity an IRI value points to.
- **Type chip** — one type of the displayed entity in the editor header; internal chips are the
  complete list of internal types saved with the entity.

These are the names used below: `ontologyCatalog…`, `displayedEntity…`, `entityNavigationHistory`,
`…NameField`, `rangeCandidates…`, `linkedEntity…`, `typeChip…`.

---

## 2. Files and classes

| Current | New |
|---|---|
| directory `components/entity-details/` | `components/entity-editor-dialog/` |
| `entity-details.component.ts` / `.html` / `.scss` | `entity-editor-dialog.component.ts` / `.html` / `.scss` |
| class `EntityDetailsComponent` | `EntityEditorDialogComponent` |
| selector `app-entity-details` (never used in a template: dialog only) | `app-entity-editor-dialog` |
| `services/entity-details-dialog.service.ts` | `services/entity-editor-dialog.service.ts` |
| class `EntityDetailsDialogService` | `EntityEditorDialogService` |
| interface `RangeOptions` | `RangeCandidates` |
| *(new)* | interface `RangeCandidateGroup { typeIri; typeLabel; candidateEntities }` (the inline type repeated 3×) |
| *(new)* | interface `EntityEditorDialogData { ontologyCatalog; initialEntityIri }` |
| *(new)* | interface `TypeChip { label; iri; source; datasourceShortName; ontologyNamespace }` |

Occurrences to update (complete list from `grep -rn "EntityDetails\|entity-details"`):

- `services/entity-details-dialog.service.ts` (import, class, return types ×2)
- `components/gestion-ressources/gestion-ressources.component.ts` (import, constructor param type,
  `openEntityDetailsDialog()` → `openEntityEditorDialog()` at its 2 sites)
- `components/sparql/sparql.component.ts`, `components/nl-query-dialog/nl-query-dialog.component.ts`,
  `components/data-matching/matching-review-panel/matching-review-panel.component.ts`,
  `components/data-matching/matching-comparison-dialog/matching-comparison-dialog.component.ts`
  (import path + type)
- in these 5 callers, the field `entityDialog` → `entityEditorDialogService`
- comment in `components/create-entity/create-entity.component.ts:157` (`entity-details'
  editEntity()` → `entity-editor-dialog's saveDisplayedEntityToInternalSource()`)
- **Not** to rename: `GestionRessourcesService.getEntityDetails()` (an HTTP method, out of scope,
  §8) — it only matches the grep.

Documentation:

- `CLAUDE.md` (git-ignored, but kept up to date): the `entity-details` bullet of *Frontend component
  relations* (`entity-details`, `displayName`, `editEntity`, `main_Properties`, `#valueList`,
  `rangeOptions`), the *Services* list (`EntityDetailsDialogService`), the "Same as" bullet.
- `GLOSSARY.md`: *Entity editor* (`entity-details` → `entity-editor-dialog`).
- `README.md`, `Doc/Manual.md`: no occurrence.
- `.claude/plans/*.md` (`entity-details-restyle`, `data-matching`, `natural-language-query-dialog`,
  `plan-include-subtypes-dropdown`, `another-question-in-the-linked-spark`): historical records of
  past work, **left unchanged**.

---

## 3. Dialog input (service ↔ component)

| Current | New | Notes |
|---|---|---|
| data key `ontologyLabels` | `ontologyCatalog` | both sides: `EntityEditorDialogService.open()` and the component |
| data key `selectedEntityId` | `initialEntityIri` | idem |
| `open(ontologyLabels, entityIri)` param | `open(ontologyCatalog, entityIri)` | |
| `openLoadingTypes(entityIri)` | `openLoadingOntologyCatalog(entityIri)` | 4 callers; local `labels` → `ontologyCatalog` |
| `gestionService` (field of the service) | `gestionRessourcesService` | |

---

## 4. Component fields

| Current | New |
|---|---|
| `RICO_NAME_PREDICATE` | `RICO_NAME_PROPERTY_IRI` |
| `selectedEntityId` | `initialEntityIri` |
| `ontologyLabels` | `ontologyCatalog` (keyed by namespace; type it `Record<string, any>`, it is not an array — type-only change) |
| `stack` | `entityNavigationHistory` |
| `selectedEntity` | `displayedEntity` |
| `allEntityTypesChips` | `typeChips` |
| `gestionRessourceService` | `gestionRessourcesService` (the class name) |
| `cdr` | `changeDetectorRef` |
| `dialog` | `matDialog` |
| `snackBar` | unchanged |
| `rangeOptions` | `rangeCandidatesByCacheKey` |
| `ontologyEntries` | `ontologyTabsInDisplayOrder` (must stay in the order of the template's `keyvalue:` loop: `onOntologyTabSelected(index)` indexes it) |
| `selectedOntologyTab` | `activeOntologyTab` |
| constructor `data` | `dialogData: EntityEditorDialogData` |
| constructor `dialogRef` | `entityEditorDialogRef` |

Fields that the component **adds to each ontology catalog entry** (frontend only, never sent to the
backend — `saveDisplayedEntityToInternalSource` sends only `{predicate, kind, values}`; checked: no
other component reads them):

| Current | New |
|---|---|
| `entry.entities` | `entry.otherPropertiesOfDisplayedEntity` |
| `entry.main_Properties` | `entry.mainPropertyRowsOfDisplayedEntityByType` |
| `entry.nameProperty` | `entry.namePropertyOfDisplayedEntity` |

`entry.mainProperties` (configuration, from `configuration.json`) keeps its name: it is the backend's.

Fields of `RangeCandidates`:

| Current | New |
|---|---|
| `loading` | `isLoading` |
| `groups` | `candidateGroupsByType` |
| `all` | `allCandidateEntities` |
| group `entities` | `candidateEntities` |

Type chip field `ontology` (holds a namespace or `null`) → `ontologyNamespace`. The other chip fields
(`label`, `iri`, `source`, `datasourceShortName`) are **kept**: `create-entity` reads them (and parses
`label` as `prefix:LocalName`).

---

## 5. Component methods and their locals

Each row: current → new; then the locals of the method. "Template" means the name is also used in the
HTML.

### Header, navigation, saving

| Current | New | Locals |
|---|---|---|
| `get displayName` (template) | `get displayedEntityName` | `entry` → `ontologyCatalogEntry`; `name` → `nameValue`; `labelPredicates` → `FALLBACK_LABEL_PREDICATE_IRIS` (keep local); `p` → `labelProperty`; `v` → `labelValue` |
| `copyToClipboard(text)` (template) | `copyEntityIriToClipboard(entityIri)` | |
| `closeDetail()` (template) | `closeEntityEditor()` | |
| `changeSelectedEntity(entityIri)` (template) | `navigateToEntity(entityIri)` | `data` → `loadedEntity` |
| `backToPreviousEntity()` (template) | `navigateBackInEntityHistory()` | `prev` → `previousDisplayedEntity` |
| `selectEntity(entity)` | `redisplayEntityFromHistory(previousDisplayedEntity)` | |
| `ngOnInit` | unchanged | `data` → `loadedEntity` |
| `deleteEntity()` (template) | `confirmAndDeleteDisplayedEntity()` | `name` → `deletedEntityName`; `dialogRef` → `confirmDialogRef` |
| `editEntity()` (10 call sites; **not** `gestionRessourcesService.editEntity(…)`, the HTTP call inside it) | `saveDisplayedEntityToInternalSource()` | `byPredicate` → `internalValuesByPredicateIri`; `p` → `entityProperty`; `values` → `internalValuesToSave`; inner `v`/`e` → `valueToSave`/`collectedValue`; `existing` → `alreadyCollectedProperty`; `properties` → `propertiesToSave`; `payload` → `updateEntityRequest` |
| `notify(message)` | `showSnackbarMessage(message)` | |

### Types

| Current | New | Locals |
|---|---|---|
| `buildTypesChips(entityTypes, ontologies)` | `buildTypeChips(entityTypes, ontologyCatalog)` | `type` → `entityType`; `ontology` → `ontologyCatalogEntryOfType` (a `[namespace, entry]` pair) |
| `removeChip(typeUrl)` (template) | `removeInternalType(typeIri)` | |
| `openCreateEntityDialog()` (template) | `openTypeSelectorDialogToEditTypes()` | `types` → `currentTypeChips`; `dialogRef` → `typeSelectorDialogRef`; `result` → `editedTypeChips` |
| `hasTypeInOntology(namespace)` (template) | `displayedEntityHasTypeInOntology(ontologyNamespace)` | |
| `expandWithSuperClasses(typeIris, ontologyLabels)` | `typeIrisWithAllSuperclasses(typeIris, ontologyCatalog)` | `hierarchyMap` → `directSuperclassesByTypeIri`; `h` → `ontologyHierarchy`; `result` → `typeIrisAndSuperclasses`; `toVisit` → `typeIrisToVisit`; `current` → `visitedTypeIri`; `superClasses` → `directSuperclassIris`; `sup` → `superclassIri` |
| `applicableTypeLocalNames(namespaceUri, ontologyLabels)` | `localNamesOfDisplayedEntityTypesAndSuperclassesInOntology(ontologyNamespace, ontologyCatalog)` | `typeIris` → `typeIrisAndSuperclasses`; `names` → `typeLocalNames` |

### Building the ontology tabs (run in this order on every load)

| Current | New | Locals |
|---|---|---|
| `buildEntityDetails(properties, ontologyLabels)` | `distributeEntityPropertiesIntoOntologyTabs(entityProperties, ontologyCatalog)` | loop `[key, value]` → `[ontologyNamespace, ontologyCatalogEntry]`; `property` → `entityProperty` |
| `cleanProperties(ontologyLabels, selectedEntity)` | `attachOntologyDefinitionsAndBuildMainPropertyRows(ontologyCatalog, displayedEntity)` | `property` → `entityProperty`; `value` → `ontologyCatalogEntry`; `propvalue` → `propertyDefinition` |
| `checkIfEntityPropertyIsInMainProperties(selectedEntity, ontologyLabels)` | `buildMainPropertyRowsOfDisplayedEntity(displayedEntity, ontologyCatalog)` (first param unused; kept so as not to change the signature's arity) | see below |
| `extractNameProperty(ontologyLabels)` | `moveRicoNamePropertyToNameField(ontologyCatalog)` | `entities` → `otherPropertiesOfDisplayedEntity`; `propertyDefs` → `propertyDefinitionsOfOntology`; `nameProperty` → `ricoNameProperty`; `index` → `ricoNameIndexInOtherProperties`; `mainProperties` → `mainPropertyRowsByType`; `propList` → `mainPropertyRowsOfOneType`; `spliced` → `ricoNameRemovedFromMainPropertyRows`; `propDef` → `ricoNamePropertyDefinition` |
| `isRicoName(key, namespaceUri)` | `isRicoNameProperty(predicateIriOrLocalName, ontologyNamespace)` | |

Locals of `buildMainPropertyRowsOfDisplayedEntity` (the method with the most single-letter or
ambiguous names; each one is distinct):

| Current | New |
|---|---|
| `namespaceUri`, `ontologyData` | `ontologyNamespace`, `ontologyCatalogEntry` |
| `mainPropertyMap` | `configuredMainPropertiesByType` (the configuration, read only) |
| `propertyDefs` | `propertyDefinitionsOfOntology` |
| `entities` | `otherPropertiesOfDisplayedEntity` (rows are *spliced out* of it) |
| `applicableTypes` | `applicableTypeLocalNames` |
| `placed` | `predicateIrisAlreadyPlaced` |
| `typeName`, `propList` | `configuredTypeKey`, `configuredPropertyIdentifiers` |
| `entityType` | `configuredTypeLocalName` |
| `built` | `mainPropertyRowsOfThisType` |
| `propIdentifier` | `configuredPropertyIdentifier` |
| `key` | `configuredPredicateIriOrLocalName` |
| `propDef` | `propertyDefinition` |
| `predicateUri` | `predicateIri` |
| `matchedEntity`, `matchedIndex`, loop `entity`, `localName` | `existingPropertyOfEntity`, `existingPropertyIndex`, `candidateProperty`, `candidatePredicateLocalName` |
| `rangeUri`, `rangeLocalName` | `rangeIriOrIris`, `rangeLocalNameOrNames` (locals only; see §6 for the object fields) |
| `schema` | `mainPropertyRowSchema` |

### Ontology tabs

| Current | New | Locals |
|---|---|---|
| `ontologyOrderComparator` (template) | `compareOntologiesRicoFirstThenByName` | `priorityKey` → `ricoNamespaceWithoutHash` |
| `onTabChange(index)` (template) | `onOntologyTabSelected(tabIndex)` | `entry` → `selectedOntologyTab` |
| `propertyCount(ontologyEntry)` (template) | `countPropertiesWithValueInOntologyTab(ontologyCatalogEntry)` | `hasValue` → `propertyHasNonBlankValue`; `n` → `propertiesWithValueCount`; `list` → `mainPropertyRowsOfOneType` |
| `MainPropertiesisNotEmpty(obj)` (template) | `hasMainPropertyRows(mainPropertyRowsByType)` | |
| `getUsedPredicateUris(ontologyEntry)` | `predicateIrisAlreadyShownInOntologyTab(ontologyCatalogEntry)` | `used` → `shownPredicateIris`; `mainProperties` → `mainPropertyRowsByType`; `propList` → `mainPropertyRowsOfOneType`; `item` → `mainPropertyRow`; `uri` → `predicateIri`; `entities`/`entity` → `otherPropertiesOfDisplayedEntity`/`otherProperty` |

### Adding a property (PropertySelectorDialog)

| Current | New | Locals |
|---|---|---|
| `addAssociation()` (template) | `openPropertySelectorDialogToAddProperty()` | `baseTypes` → `displayedEntityTypeIris`; `typeSet` → `typeIrisWithSuperclasses`; `usedPredicates` → `predicateIrisAlreadyShown`; `matches` → `addablePropertyDefinitions`; `dialogRef` → `propertySelectorDialogRef`; `selectedPredicate` → `chosenPropertyDefinition` |
| `addPropertyPlaceholder(predicateDef)` | `addEmptyValueForChosenProperty(chosenPropertyDefinition)` | `predicateUri` → `predicateIri`; `existing` → `existingPropertyOfEntity`; `kind` → `propertyKind`; `rangeUri`/`rangeLocalName` → `singleRangeIri`/`singleRangeLocalName` |

### Values (literal and IRI)

| Current | New | Locals |
|---|---|---|
| `saveLiteralEdit(propValue, property?)` (template) | `finishLiteralValueEditingAndSave(literalValue, propertyOfValue?)` | |
| `toggleLiteralEdit(propValue, property?)` (template) | `toggleLiteralValueEditing(literalValue, propertyOfValue?)` | |
| `isBlank(value)` | `isBlankValue(value)` | |
| `addNewDataTypeAuthorized(property)` (template) | `canAddEmptyLiteralValue(literalProperty)` | `value` → `existingValue` |
| `addNewDataType(property)` (template) | `addEmptyLiteralValue(literalProperty)` | |
| `onRangeDeleted(range, property)` (template, ×2) | `confirmAndDeleteValue(valueToDelete, propertyOfValue)` | `rangeValue` → `valueText`; `propertyLabel` → `propertyLabelForConfirmation`; `dialogRef` → `confirmDialogRef` |
| `extractPropertyNameFromIRI(iri)` (11 sites) | `localNameOfIri(iri)` | |
| `isFilePath(path)` (template) | `looksLikeLocalFilePath(text)` | `windowsPath`… → `windowsDrivePathPattern`, `windowsUncPathPattern`, `unixPathPattern`, `fileUrlPattern` |
| `openFileViewer(propValue, filePath)` (template) | `openFileViewerForFileLink(fileLinkValue, filePath)` | `editable` → `isInternalValue`; `dialogRef` → `fileViewerDialogRef`; `newFilePath` → `chosenFilePath` |

### Linked entities and range candidates

| Current | New | Locals |
|---|---|---|
| `onRangeSelected(event, property)` (template) | `onRangeCandidateChosen(selectChangeEvent, objectProperty)` | `selectedIri` → `chosenEntityIri`; `selectedRange` → `chosenRangeCandidate` |
| `addIriValue(property, iri, name)` | `addLinkedEntityValue(objectProperty, linkedEntityIri, linkedEntityName)` | `newValue` → `newLinkedEntityValue`; `existingProperty` → `existingPropertyOfEntity`; `alreadyExists` → `isAlreadyLinked` |
| `openCreateEntityDialogForRange(property)` (template) | `createEntityOfRangeAndLinkIt(objectProperty)` | `rangeUris` → `rangeTypeIris`; `localNames` → `rangeLocalNameOrNames`; `rangeLocalNames` → `rangeTypeLocalNames`; `ranges` → `rangeTypeChoices`; `selectionDialogRef` → `rangeTypeChoiceDialogRef`; `selectedRange` → `chosenRangeType` (**not** the same thing as `chosenRangeCandidate` above) |
| `openCreateEntityDialogWithType(rangeTypeIRI, property)` | `openTypeSelectorDialogToCreateLinkedEntity(rangeTypeIri, objectProperty)` | `created` → `createdEntity`; `nameProp` → `createdEntityNameProperty`; `name` → `createdEntityName` |
| `trackByIri(index, item)` (template) | `trackRangeCandidateByIri(index, rangeCandidate)` | |
| `rangeUrisOf(property)` (template) | `rangeTypeIrisOf(objectProperty)` | `r` → `rangeIriOrIris` |
| `rangeKey(property)` | `rangeCandidatesCacheKey(objectProperty)` | |
| `rangeOptionsOf(property)` (template ×3, `onRangeSelected`) | `rangeCandidatesOf(objectProperty)` | |
| `loadRangeOptions(property)` (template) | `loadRangeCandidatesOnce(objectProperty)` | `key` → `cacheKey`; `options` → `rangeCandidates`; `res` → `candidateEntities` |
| `preloadRangeOptions()` (5 sites) | `preloadRangeCandidatesOfActiveTab()` | `entry` → `activeOntologyCatalogEntry`; `properties` → `propertiesShownInActiveTab`; `list` → `mainPropertyRowsOfOneType`; `p` → `shownProperty` |
| `buildGroupedRanges(entities)` | `groupRangeCandidatesByMatchedType(candidateEntities)` | `groups` → `candidateGroupsByTypeIri`; `entity` → `candidateEntity`; `types` → `matchedTypeIris` |

---

## 6. Fields of the property and value objects (frontend-only)

These are added to the objects of `displayedEntity.properties` / `ontologyCatalogEntry.*` by the
component. They are frontend-only (stripped by the save), so they can be renamed — but **every
write and read site must change together**. Listed exhaustively:

| Current | New | Written by | Read by |
|---|---|---|---|
| `property.key` (predicate local name) | `property.predicateLocalName` | `distributeEntityPropertiesIntoOntologyTabs`, `moveRicoNamePropertyToNameField` (placeholder) | `confirmAndDeleteValue`; template `property.label \|\| property.key` |
| `property.label` | `property.predicateLabel` | `attachOntologyDefinitions…` | template (other properties) |
| `property.rangeUri` | `property.rangeIriOrIris` | `attachOntologyDefinitions…` (array or null), `addEmptyValueForChosenProperty` (string, possibly `''`) | `rangeTypeIrisOf`, `createEntityOfRangeAndLinkIt` |
| `property.rangeLocalName` | `property.rangeLocalNameOrNames` | idem | template `rangeName: property.rangeLocalName`, `createEntityOfRangeAndLinkIt` |
| `schema.rangeUri` / `schema.rangeLocalName` (the schema objects built by the component) | `schema.rangeIriOrIris` / `schema.rangeLocalNameOrNames` | `buildMainPropertyRows…`, `moveRicoNamePropertyToNameField` | `rangeTypeIrisOf`, `createEntityOfRangeAndLinkIt`, template `property.schema?.rangeLocalName` |
| `value.editing` | `value.isBeingEdited` | `toggle…`, `finish…`, `addEmptyLiteralValue`, `moveRicoName…`, `addEmptyValueForChosenProperty` | `confirmAndDeleteValue`; template (5×, including `(keydown.escape)="propValue.editing = false"`) |

**Caution — `schema` has two shapes.** The backend attaches `schema` as an `OntologyPropertyDto`
(`ranges`, `label`, `cardinality`, …); the component *overwrites* it for main property rows with its
own shape (`rangeUri`, `rangeLocalName`, …). The other properties keep the backend shape, and their
range is read from the property-level `rangeUri`, not from `schema`. Renaming `schema.rangeUri`
touches only the component-built shape; the backend fields (`label`, `cardinality`, `uri`,
`domainUri`, `datatypeUri`, …) keep their names. `value.name`, `value.source`,
`value.datasourceShortName`, `value.value`, `value.datatype`, `value.lang`, `property.predicate`,
`property.kind`, `property.values` are backend fields: **unchanged**.

This section is the riskiest; do it as a separate commit after §2–§5, and grep each old field name
(`\.key\b`, `\.label\b`, `rangeUri`, `rangeLocalName`, `\.editing\b`) in the component directory
afterwards: zero hits expected except the backend `schema.label`, chip `label`, and `KeyValue.key`
of the tab loop (now `ontologyTab.key`).

---

## 7. Template and stylesheet

| Current | New |
|---|---|
| `*ngFor="let item of ontologyLabels \| keyvalue:…"` | `let ontologyTab of ontologyCatalog \| keyvalue:compareOntologiesRicoFirstThenByName` (`ontologyTab.key` = namespace, `ontologyTab.value` = catalog entry) |
| `count` | `propertiesWithValueCount` |
| `nameProp` | `ricoNameProperty` |
| `mainProp` | `mainPropertyRowsOfOneType` |
| `#propertyRow` / `#valueList` | `#propertyRowTemplate` / `#valueListTemplate` |
| context `label` | `propertyLabel` |
| context `rangeName` | `rangeLocalNameLabel` |
| context `alwaysShowIri` | `showLinkPickerWithoutValue` (main rows show the drop-down even when empty) |
| context `allowAdd` | `allowAddingLiteralValue` |
| `propValue` | `propertyValue` |
| `s` / `ds` (Same as) | `sameAsEntity` / `sameAsDataSourceShortName` |
| `type` (chips) | `typeChip` |
| `g` / `t` (drop-down) | `rangeCandidateGroup` / `rangeCandidate` |
| SCSS / template class `.entity-tabs` | `.ontology-tabs` |

---

## 8. Out of scope (not renamed here, possible follow-ups)

- Data keys of the dialogs this component opens: `CreateEntityComponent` (`types`, `ontologiesData`,
  `update`, `fullType`), `RicoPropertiesComponent` (`predicates`, `predefinedRanges`,
  `removeProperty`, `hierarchy`), `RangeSelectionDialogComponent` (`ranges[].uri/localName`), and
  their own class names (`create-entity` → *TypeSelectorDialog*, `rico-properties` →
  *PropertySelectorDialog* in the glossary). Each deserves its own audit.
- `GestionRessourcesService` methods (`getEntityDetails`, `editEntity`, `getAllEntitiesByType`) and
  `gestion-ressources`' own `ontologyLabels` field (the same ontology catalog).
- Backend DTO fields.

---

## 9. Oddities seen, left unchanged by the renaming (no behaviour change allowed)

**Fixed on 2026-12-08, after the renaming commit 5720ed9:** the tabs' per-entity state moved to `ontologyTabContentByNamespace` (the catalog is now only read); `initialEntityIri` and `ontologyCatalog` are `readonly`, set once in the constructor; the never-read `lang` copies were removed; `canAddEmptyLiteralValue` uses `isBlankValue`; the unused parameter was removed.

- The component mutates the ontology catalog object it receives, which is the very object of the
  Entities page: `otherPropertiesOfDisplayedEntity` etc. live on a shared object.
- `initialEntityIri` (ex-`selectedEntityId`) is assigned twice (constructor and `ngOnInit`) and is not
  updated by navigation.
- Schemas built by the component read `propertyDefinition.lang`, but `OntologyPropertyDto` serializes
  `language`: that field is always `undefined`.
- `canAddEmptyLiteralValue` calls `.trim()` on the value, unlike `isBlankValue`.
- `buildMainPropertyRowsOfDisplayedEntity`'s first parameter is unused.

---

## 10. Execution and verification

1. `git mv` the directory and the service file; rename classes and imports (§2, §3). Build.
2. Fields and methods (§4, §5), template (§7). Use the TypeScript language server's *rename symbol*
   for class members, so that template references follow; check each template name by hand
   (`ng build` reports unknown members in strict templates).
3. Object fields (§6), in a separate commit, with the greps above.
4. Docs (§2).
5. Verify: `cd Frontend && npx tsc -p tsconfig.app.json --noEmit` and `ng build`; then manually, in
   the UI: open an entity from the Entities page, the SPARQL page and the data matching page; edit,
   add and delete a literal value; edit the name; add a linked entity from the drop-down and with
   *Create* (single and multiple ranges); add a property; add/remove a type; navigate through a
   linked entity and *Same as*, then *Back*; switch tabs (drop-down preloaded, counts in tab labels);
   open a file link; delete an entity.

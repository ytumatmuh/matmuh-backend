package com.matmuh.matmuhsite.business.constants;

public class CmsMessages {
    public static final String BLOCKS_NOT_NULL = "Blocks cannot be null";
    public static final String SLUG_NOT_BLANK = "Slug cannot be null or empty";
    public static final String BLOCK_PATH_NOT_BLANK =  "Block path cannot be null or empty";
    public static final String VALUE_NOT_NULL = "Value cannot be null";
    public static final String BLOCK_TYPE_NOT_NULL = "Block type cannot be null";
    public static final String DEFAULT_VALUE_NOT_NULL = "Default value cannot be null";
    public static final String DATA_NOT_NULL = "Data cannot be null";

    public static final String COLLECTION_NOT_FOUND = "Collection not found: ";
    public static final String COLLECTION_ITEM_NOT_FOUND = "Collection item not found: ";
    public static final String VERSION_CONFLICT = "Version conflict: item was modified by someone else.";
    public static final String RESEED_CONFLICT = "A block was published while sync was reseeding it; nothing was applied, re-run the sync: ";
    public static final String VERSION_REQUIRED_FOR_EXISTING = "Version is required when writing to existing item: ";
    public static final String LOCALE_NOT_DECLARED = "Locale is not declared for this site: ";
    public static final String LOCALE_REQUIRED_FOR_WRITE = "Locale is required for writes here. Available: ";
    public static final String LOCALE_INVALID = "Invalid locale code: ";
    public static final String COLLECTION_NOT_ARCHIVABLE = "Collection is provider-backed: a deleted row is soft-deleted in its own table and cannot be listed back from the CMS archive: ";
    public static final String USE_REST_DELETE = " Delete it over REST instead: ";
    public static final String AUTO_GENERATED_USE_POST = "This collection uses auto-generated slugs; use POST to create items.";
    public static final String USER_DEFINED_USE_PUT = "This collection uses user-defined slugs; use PUT to create items.";
    public static final String SLUG_SOURCE_FIELD_MISSING = "Cannot generate slug: source field is missing or empty.";
    public static final String SLUG_REQUIRED = "Slug is required.";
    public static final String VERSION_REQUIRED_FOR_RENAME = "Version is required when renaming a slug.";
    public static final String SLUG_NOT_EDITABLE = "Slug is not editable for this collection.";
    public static final String SLUG_RENAME_NOT_SUPPORTED = "Slug rename is not supported for this collection.";
    public static final String SLUG_TAKEN = "Slug is already taken: ";
    public static final String SLUG_HELD_BY_ALIAS = "Slug is held as an alias of another item: ";
    public static final String SLUG_MOVED = "Slug is an old address; the item now lives at: ";
    public static final String TRANSLATION_GROUP_NOT_FOUND = "Translation group has no item in this collection: ";
    public static final String TRANSLATION_ALREADY_EXISTS = "The translation group already has an item in locale: ";
    public static final String ALIAS_NOT_FOUND = "Alias not found: ";
    public static final String COLLECTION_NOT_PURGEABLE = "Collection is provider-backed and has no archive to purge: ";
    public static final String PURGE_REQUIRES_ARCHIVED = "Only archived items can be purged; archive it first: ";
    public static final String TOO_MANY_SLUGS = "Too many slugs in one lookup; the limit is ";
    public static final String PROVIDER_SEARCH_UNSUPPORTED = "Text search (q) is not supported; use the filterable fields of the schema instead: ";
    public static final String PARAMETER_REQUIRED = "Missing required parameter: ";
    public static final String PARAMETER_INVALID = "Invalid value for parameter: ";
    public static final String FILE_PART_REQUIRED = "Multipart part 'file' is required.";

    public static final String SYNCED_BY_DEPLOY_PIPELINE = "deploy-pipeline";
}

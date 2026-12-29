-- V6: Switch shop media columns from Cloudinary to ImageKit and extend audit_log actions

ALTER TABLE shop_photos
    RENAME COLUMN cloudinary_public_id TO imagekit_file_id;
ALTER TABLE shop_photos
    RENAME CONSTRAINT uq_shop_photos_public_id TO uq_shop_photos_imagekit_file_id;
ALTER TABLE shop_photos
    ADD COLUMN file_path TEXT NOT NULL DEFAULT '';
ALTER TABLE shop_photos
    ALTER COLUMN file_path DROP DEFAULT;

ALTER TABLE shop_documents
    RENAME COLUMN cloudinary_public_id TO imagekit_file_id;
ALTER TABLE shop_documents
    RENAME CONSTRAINT uq_shop_documents_public_id TO uq_shop_documents_imagekit_file_id;
ALTER TABLE shop_documents
    ADD COLUMN file_path TEXT NOT NULL DEFAULT '';
ALTER TABLE shop_documents
    ALTER COLUMN file_path DROP DEFAULT;

ALTER TABLE audit_log
    DROP CONSTRAINT chk_audit_log_action;
ALTER TABLE audit_log
    ADD CONSTRAINT chk_audit_log_action CHECK (action IN (
        'STAFF_CREATED',
        'STAFF_PASSWORD_RESET',
        'STAFF_DEACTIVATED',
        'STAFF_REACTIVATED',
        'ADMIN_CREATED',
        'ADMIN_MFA_SETUP',
        'ADMIN_MFA_RESET',
        'ADMIN_PASSWORD_RESET',
        'SHOP_REAPPROVAL_REQUIRED'
    ));

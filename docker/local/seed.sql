-- Local login: admin / admin. Mark the demo account as ready to use.
UPDATE forward_system.users
SET password = '$2b$10$xYMmpPAjqatY7MxJ2Xf.Y.k/GIjDg9wAFqfsN3gE0DZC8DmjOITwi',
    last_version_of_user_agreement_signed = true
WHERE username = 'admin';

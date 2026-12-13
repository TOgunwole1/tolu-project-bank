-- V3: login was removed from the API (accounts are now addressed by user id).
-- Drops every stored username and password hash. Cannot be undone.

DROP TABLE IF EXISTS login;

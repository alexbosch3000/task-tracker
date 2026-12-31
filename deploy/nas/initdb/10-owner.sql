-- Run once, by the image of PostgreSQL, when the data folder is empty.
-- The application owns its database without being a superuser: it cannot read files nor run programs on the server.
\getenv password POSTGRES_PASSWORD
CREATE ROLE tasktracker LOGIN PASSWORD :'password';
CREATE DATABASE tasktracker OWNER tasktracker;
-- The image gives the same password to the superuser. Without one, it can only connect from inside the container.
ALTER ROLE postgres PASSWORD NULL;

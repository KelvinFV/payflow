-- Roda uma única vez, quando o volume está vazio.
-- \getenv evita escrever a senha no arquivo ou na linha de comando.
\getenv app_user PAYFLOW_DB_USER
\getenv app_password PAYFLOW_DB_PASSWORD

CREATE ROLE :"app_user" LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION
    PASSWORD :'app_password';

-- Dono do banco: o Flyway precisa criar tabelas.
CREATE DATABASE payflow OWNER :"app_user";
REVOKE ALL ON DATABASE payflow FROM PUBLIC;

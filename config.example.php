<?php

return [
    'dsn' => 'mysql:host=127.0.0.1;port=3306;dbname=fuel_log;charset=utf8mb4',
    'username' => 'fuel_log',
    'password' => 'replace-with-the-application-database-password',
    // Schema holding the shared accounts table (id, username, password_hash). See database/auth-schema.sql.
    'auth_database' => 'auth',
    'timezone' => 'Europe/Warsaw',
    'allow_signup' => true,
];

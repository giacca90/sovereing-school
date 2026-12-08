// Inicializa el replica set de nodo único
try {
	rs.initiate({ _id: "rs0", version: 1, members: [{ _id: 0, host: "sovschool-mongo:27017" }] });
	print("Replica set iniciado");
} catch (e) {
	print("Replica set ya iniciado o error: " + e.message);
}

// Esperamos unos segundos a que el nodo asuma el rol de Primary para las inserciones
sleep(3000);

// Crear usuario de aplicación en admin
db = db.getSiblingDB("admin");
try {
    db.createUser({
        user: "sovschool_user",
        pwd: "sovschool_password",
        roles: [
            { role: "readWrite", db: "SovSchoolChat" },
            { role: "readWrite", db: "SovSchoolStream" }
        ]
    });
    print("Usuario sovschool_user creado con éxito");
} catch (e) {
    print("Usuario ya existe o error: " + e.message);
}

// Base de datos SovSchoolChat
db = db.getSiblingDB("SovSchoolChat");
db.courses_chat.insertOne({ createdAt: new Date() });
db.messages_chat.insertOne({ createdAt: new Date() });
db.users_chat.insertOne({ createdAt: new Date() });

// Base de datos SovSchoolStream
db = db.getSiblingDB("SovSchoolStream");
db.presets.insertOne({ createdAt: new Date() });
db.user_courses.insertOne({ createdAt: new Date() });

print("¡Bases de datos inicializadas y sembradas con éxito!");

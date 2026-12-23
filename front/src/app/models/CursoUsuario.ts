export class CursoUsuario {
	public status: number;
	public statusCurso: StatusCurso;

	constructor(_status: number, _statusCurso: StatusCurso) {
		this.status = _status;
		this.statusCurso = _statusCurso;
	}
}

export class StatusCurso {
	public idUsuario: number;

	public idCurso: number;

	public clases: Set<StatusClase>;

	constructor(_idUsuario: number, _idCurso: number, _clases: Set<StatusClase>) {
		this.idUsuario = _idUsuario;
		this.idCurso = _idCurso;
		this.clases = _clases;
	}
}

export class StatusClase {
	public idClase: number;

	public completed: boolean;

	public totalSegments: number;

	public progress: Set<number>;

	constructor(_idClase: number, _completed: boolean, _totalSegments: number, _progress: Set<number>) {
		this.idClase = _idClase;
		this.completed = _completed;
		this.totalSegments = _totalSegments;
		this.progress = _progress;
	}
}

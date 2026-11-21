import { isPlatformServer } from '@angular/common';
import { HttpClient, HttpHeaders } from '@angular/common/http';
import { Inject, Injectable, PLATFORM_ID, TransferState, makeStateKey } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { getGlobalInitCache, setGlobalInitCache } from '../../init-cache';
import { Curso } from '../models/Curso';
import { Estadistica } from '../models/Estadistica';
import { Init } from '../models/Init';
import { Usuario } from '../models/Usuario';
import { CursosService } from './cursos.service';
import { LoginService } from './login.service';
import { UsuariosService } from './usuarios.service';

const INIT_KEY = makeStateKey<Init>('init-data');

@Injectable({ providedIn: 'root' })
export class InitService {
	public estadistica: Estadistica | null = null;
	private initDataCache: Init | null = null;

	headers = new HttpHeaders({
		'Authorization': 'Basic Visitante:visitante',
	});

	constructor(
		private readonly http: HttpClient,
		private readonly cursoService: CursosService,
		private readonly usuarioService: UsuariosService,
		private readonly transferState: TransferState,
		private readonly loginService: LoginService,
		@Inject(PLATFORM_ID) private readonly platformId: Object,
	) {}

	/**
	 * Obtiene la URL del endpoint de inicialización.
	 * @returns {string} URL del endpoint.
	 */
	get apiUrl(): string {
		// Ruta al contenedor
		if (isPlatformServer(this.platformId)) {
			return process.env['BACK_BASE_DOCKER'] + '/init';
		} else if (globalThis.window !== undefined && (globalThis.window as any).__env) {
			return (globalThis.window as any).__env.BACK_BASE + '/init';
		} else if (process.env['BACK_BASE']) {
			return process.env['BACK_BASE'] + '/init';
		}
		return 'https://localhost:8080/init';
	}

	/**
	 * Función que carga los datos de inicio desde el backend
	 * Sirve para el pre-renderizado de la pagina, y para evitar llamadas al backend
	 * @returns
	 */
	async carga(): Promise<boolean> {
		// 1. Cache en memoria del cliente (SPA)
		if (this.initDataCache) {
			this.cargarEnServicios(this.initDataCache);
			return true;
		}

		// 2️⃣ TransferState (SSR → cliente)
		if (this.transferState.hasKey(INIT_KEY)) {
			const data: Init = this.transferState.get(INIT_KEY, null as any);

			this.cargarEnServicios(data);

			return true;
		}

		// 3️⃣ Cache global SSR
		if (isPlatformServer(this.platformId)) {
			const cached = getGlobalInitCache();
			if (cached) {
				this.cargarEnServicios(cached);
				this.transferState.set(INIT_KEY, cached);
				return true;
			}
		}

		// 4️⃣ Fetch real al backend
		try {
			const response: Init = await firstValueFrom(this.http.get<Init>(this.apiUrl, { headers: this.headers, withCredentials: true }));
			if (isPlatformServer(this.platformId)) {
				// Guardamos en cache global SSR
				setGlobalInitCache(response);
				// Pasamos datos al browser
				this.transferState.set(INIT_KEY, response);
			} else {
				this.initDataCache = response;
			}

			this.cargarEnServicios(response);

			return true;
		} catch (e) {
			console.error('[InitService] Error al cargar init-data:', e);
			return false;
		}
	}

	/**
	 * Carga el usuario y el initToken desde /auth
	 */
	public async cargarUsuario() {
		try {
			const usuario = await firstValueFrom(this.http.get<Usuario | null>(this.apiUrl + '/auth', { headers: this.headers, withCredentials: true }));
			this.loginService.usuario.set(usuario);
		} catch (err) {
			console.warn('[InitService] Error al obtener usuario desde /auth:', err);
			this.loginService.usuario.set(null);
		}
	}

	/**
	 * Carga los datos de inicio en los servicios que los necesitan
	 * @param data Datos de inicio :Init
	 */
	/**
	 * Distribuye los datos de inicialización a los servicios correspondientes.
	 * @param {Init} data - Objeto con los datos de inicialización.
	 * @private
	 */
	private cargarEnServicios(data: Init) {
		this.usuarioService.profes = data.profesInit.map((profe) => new Usuario(profe.idUsuario, profe.nombreUsuario, profe.fotoUsuario, profe.presentacion));
		this.cursoService.cursos.set(
			data.cursosInit.map((curso) => {
				const profes: number[] = curso.profesoresCurso.map((id) => this.usuarioService.profes.find((p) => p.idUsuario === id)?.idUsuario ?? 0);
				return new Curso(curso.idCurso, curso.nombreCurso, profes, curso.descripcionCorta, curso.imagenCurso);
			}),
		);

		this.estadistica = data.estadistica;
	}

	preloadFromGlobalCache() {
		const cached = getGlobalInitCache();
		if (cached) {
			this.transferState.set(INIT_KEY, cached);
		}
	}
}

import { DOCUMENT, isPlatformBrowser } from '@angular/common';
import { Component, computed, ElementRef, HostListener, Inject, OnDestroy, OnInit, PLATFORM_ID, Renderer2, signal, viewChild } from '@angular/core';
import { ActivatedRoute, Params, Router } from '@angular/router';
import { Subscription } from 'rxjs';
import { take } from 'rxjs/operators';
import videojs from 'video.js';
import type Player from 'video.js/dist/types/player';
import { Clase } from '../../models/Clase';
import { ClaseChat } from '../../models/ClaseChat';
import { Curso } from '../../models/Curso';
import { StatusClase, StatusCurso } from '../../models/CursoUsuario';
import { CursosService } from '../../services/cursos.service';
import { StreamingService } from '../../services/streaming.service';
import { ChatComponent } from '../chat/chat/chat.component';

type VideoJsPlayer = ReturnType<typeof videojs>;

interface QualityLevel {
	height: number;
	enabled: boolean;
}

interface QualityLevels extends Iterable<QualityLevel> {
	on(event: 'addqualitylevel', callback: () => void): void;
}

interface BandwidthEstimator {
	sample(bytes: number, durationMs: number): void;
}

interface VhsTech {
	autoLevelEnabled: boolean;
	bandwidthEstimator?: BandwidthEstimator;
}

@Component({
	selector: 'app-reproduction',
	imports: [ChatComponent],
	templateUrl: './reproduction.component.html',
	styleUrl: './reproduction.component.css',
})
export class ReproductionComponent implements OnInit, OnDestroy {
	public idCurso: number = 0;
	public idClase: number = 0;
	public momento: number | null = null;
	//private segmentReported: Set<number> = new Set<number>();
	private preguntasGuardadas = new Set<HTMLDivElement>();
	private segmentosMarcados = new Set<HTMLDivElement>();
	private segmentosMarcadosLive = new Set<HTMLDivElement>();

	//private statusCurso: StatusCurso | null = null;
	private statusCurso = signal<StatusCurso | null>(null);
	private readonly onTimeUpdate = () => this.registraProgreso();

	private readonly isBrowser: boolean;
	private readonly subscription: Subscription = new Subscription();
	loading = signal<boolean>(true);
	curso = signal<Curso | null>(null);
	clase = signal<Clase | null>(null);
	chatComponent = viewChild<ChatComponent>(ChatComponent);
	videoElement = viewChild<ElementRef<HTMLVideoElement>>('videoElement');
	backStream: string = '';
	player: Player | null = null;
	vista = signal<number>(0); // 0: Contenido, 1: Chat

	// Estado para UI dinámica
	contextMenu = signal<{ x: number; y: number; time: number } | null>(null);
	hoveredMarker = signal<{ message: string; x: number; y: number; idMensaje: string } | null>(null);

	/**
	 * Constructor del componente.
	 * @param {ActivatedRoute} route - Ruta activada.
	 * @param {Object} platformId - ID de la plataforma.
	 * @param {Document} document - Documento.
	 * @param {CursosService} cursoService - Servicio de cursos.
	 * @param {StreamingService} streamingService - Servicio de streaming.
	 * @param {Router} router - Router de Angular.
	 * @param {Renderer2} renderer - Renderer2 de Angular.
	 */
	constructor(
		private readonly route: ActivatedRoute,
		@Inject(PLATFORM_ID) private readonly platformId: object,
		@Inject(DOCUMENT) private readonly document: Document,
		public cursoService: CursosService,
		public streamingService: StreamingService,
		public router: Router,
		private readonly renderer: Renderer2,
	) {
		this.isBrowser = isPlatformBrowser(platformId);
	}

	/**
	 * Manejador de clics en el documento para cerrar menús contextuales.
	 * @param {MouseEvent} event - Evento de ratón.
	 */
	@HostListener('document:click', ['$event'])
	onDocumentClick(event: MouseEvent) {
		if (this.contextMenu()) {
			this.contextMenu.set(null);
		}
	}

	/**
	 * Inicialización del componente.
	 */
	ngOnInit(): void {
		if (isPlatformBrowser(this.platformId)) {
			this.backStream = (globalThis.window as any).__env?.BACK_STREAM ?? '';
		}

		this.subscription.add(
			this.route.params.subscribe((params) => {
				this.idCurso = Number(params['idCurso']);
				this.idClase = Number(params['idClase']);

				this.cursoService
					.getStatusCurso(this.idCurso)
					.pipe(take(1))
					.subscribe({
						next: (cursoUsuario) => {
							if (!cursoUsuario) {
								alert('Este curso no está disponible');
								this.router.navigate(['/']);
								return;
							}
							if (this.idClase === 0) {
								if (cursoUsuario.status) {
									this.router.navigate(['/repro/' + this.idCurso + '/' + cursoUsuario.status]).catch((e) => console.error('Error navegando a la clase: ' + e));
								}
								return;
							}

							if (cursoUsuario.statusCurso) {
								this.statusCurso.set(cursoUsuario.statusCurso);
								//this.statusCurso = cursoUsuario.statusCurso;
							}
							this.loadData();
						},
						error: (e) => {
							console.error('Error en recibir el estado del curso: ' + e.message);
						},
					});
				this.segmentosMarcadosLive.forEach((s) => s.remove());
				this.segmentosMarcadosLive.clear();
			}),
		);

		this.subscription.add(
			this.route.queryParams.subscribe((qparams: Params) => {
				this.momento = Number(qparams['momento']) || null;
				if (this.momento != null) {
					this.loadData();
				}
			}),
		);
	}

	/**
	 * Carga los datos de la clase y el curso.
	 */
	private loadData() {
		return this.cursoService
			.getCurso(this.idCurso)
			.then((result) => {
				this.curso.set(result);
				let clases = this.curso()?.clasesCurso;
				if (clases) {
					const result = clases.find((clase) => clase.idClase == this.idClase);
					if (result) {
						this.clase.set(result);
						this.getVideo();
					}
				}
			})
			.catch((error) => {
				console.error('Error loading curso:', error);
			});
	}

	private async getVideo() {
		if (!this.isBrowser) return; // 🛡️ Protección SSR
		this.limpiaVideoJs();
		try {
			const video: HTMLVideoElement = this.videoElement()!.nativeElement;
			if (!video) {
				console.warn('Elemento de video no encontrado');
				return;
			}

			// 📦 Importación dinámica
			const videojsModule = await import('video.js');
			const videojs = videojsModule.default;

			// Importar quality-levels
			await import('videojs-contrib-quality-levels');

			this.player = videojs(video, {
				controls: true,
				autoplay: true,
				preload: 'auto',
				techOrder: ['html5'],
				html5: {
					vhs: {
						withCredentials: true,
						enableLowInitialPlaylist: false,
						maxBufferLength: 3, // segundos de buffer máximo (prueba con 10-20)
					},
				},
			});

			this.player.src({
				src: `${this.backStream}/${this.idCurso}/${this.idClase}/master.m3u8`,
				type: 'application/x-mpegURL',
				withCredentials: true,
			});

			this.player.ready(() => this.configuraPlayer());

			// Registrar progreso de fragmentos
			this.player.one('loadedmetadata', () => {
				this.esperarChatComponent();
				this.marcarPartesVistas();

				if (this.momento) {
					this.player?.currentTime(this.momento > 3 ? this.momento - 3 : this.momento);
					this.router.navigate([], {
						queryParams: { momento: null },
						queryParamsHandling: 'merge',
						replaceUrl: true,
					});
				}
			});
			this.player.on('timeupdate', this.onTimeUpdate);
			this.player.on('pause', this.onTimeUpdate);
			this.player.on('seeked', this.onTimeUpdate);
			this.player.on('fullscreenchange', this.onTimeUpdate);
		} catch (error) {
			console.error('Error loading video:', error);
		}
	}

	private limpiaVideoJs() {
		this.player?.off('timeupdate', this.onTimeUpdate);
		this.player?.off('pause', this.onTimeUpdate);
		this.player?.off('seeked', this.onTimeUpdate);
		this.player?.off('fullscreenchange', this.onTimeUpdate);
	}

	private configuraPlayer(): void {
		const qualityPlayer = this.player as VideoJsPlayer & { qualityLevels(): QualityLevels };
		const qualityLevels = qualityPlayer.qualityLevels();
		const vhs = (this.player?.tech() as unknown as { vhs: VhsTech }).vhs;

		// ✅ Activar modo automático desde el inicio
		for (let ql of qualityLevels) {
			ql.enabled = true;
		}
		vhs.autoLevelEnabled = true;

		const controlBar = this.player?.getChild('ControlBar');
		const progressControl = controlBar?.getChild('ProgressControl');
		const seekBar = progressControl?.getChild('SeekBar');

		if (controlBar?.el().querySelector('#vjs-quality-selector')) return;

		const wrapper: HTMLDivElement = this.renderer.createElement('div');
		this.renderer.setProperty(wrapper, 'id', 'vjs-quality-selector');
		this.renderer.setStyle(wrapper, 'position', 'relative');
		this.renderer.setStyle(wrapper, 'marginLeft', '10px');

		const button: HTMLButtonElement = this.renderer.createElement('button');
		this.renderer.setProperty(button, 'textContent', 'Auto ▾');
		this.renderer.setStyle(button, 'padding', '4px');
		this.renderer.setStyle(button, 'margin', '4px');
		this.renderer.setStyle(button, 'background', '#222');
		this.renderer.setStyle(button, 'color', 'white');
		this.renderer.setStyle(button, 'border', '1px solid #444');
		this.renderer.setStyle(button, 'borderRadius', '4px');
		this.renderer.setStyle(button, 'cursor', 'pointer');
		this.renderer.setStyle(button, 'fontSize', '12px');

		const menu: HTMLDivElement = this.renderer.createElement('div');
		this.renderer.setStyle(menu, 'position', 'absolute');
		this.renderer.setStyle(menu, 'bottom', '120%');
		this.renderer.setStyle(menu, 'left', '0');
		this.renderer.setStyle(menu, 'background', '#222');
		this.renderer.setStyle(menu, 'border', '1px solid #444');
		this.renderer.setStyle(menu, 'borderRadius', '4px');
		this.renderer.setStyle(menu, 'padding', '4px 0');
		this.renderer.setStyle(menu, 'display', 'none');
		this.renderer.setStyle(menu, 'zIndex', '1000');
		this.renderer.setStyle(menu, 'minWidth', '80px');

		let currentSelection = 'auto';

		const updateMenuHighlight = () => {
			const items: NodeListOf<HTMLElement> = menu.querySelectorAll('[data-quality]');
			items.forEach((item) => {
				const isActive = item.dataset['quality'] === String(currentSelection);

				this.renderer.setStyle(item, 'padding', '6px 12px');
				this.renderer.setStyle(item, 'cursor', 'pointer');
				this.renderer.setStyle(item, 'background', isActive ? '#555' : 'transparent');
				this.renderer.setStyle(item, 'fontWeight', isActive ? 'bold' : 'normal');
				this.renderer.setStyle(item, 'color', 'white');
			});
			this.renderer.setProperty(button, 'textContent', `${currentSelection === 'auto' ? 'Auto' : currentSelection + 'p'} ▾`);
		};

		this.renderer.listen(button, 'click', (e: MouseEvent) => {
			e.stopPropagation();
			const isHidden = menu.style.display === 'none';
			this.renderer.setStyle(menu, 'display', isHidden ? 'block' : 'none');
		});

		this.renderer.listen(this.document, 'click', () => {
			this.renderer.setStyle(menu, 'display', 'none');
		});

		const added = new Set<number>();
		qualityLevels.on('addqualitylevel', () => {
			let changes = false;
			for (const ql of qualityLevels) {
				if (!added.has(ql.height)) {
					added.add(ql.height);
					changes = true;
				}
			}
			if (!changes) return;

			this.renderer.setProperty(menu, 'innerHTML', '');

			// Auto
			const autoItem: HTMLDivElement = this.renderer.createElement('div');
			this.renderer.setProperty(autoItem, 'textContent', 'Auto');
			this.renderer.setAttribute(autoItem, 'data-quality', 'auto');
			this.renderer.listen(autoItem, 'click', () => {
				currentSelection = 'auto';
				for (const ql of qualityLevels) {
					ql.enabled = true;
				}

				vhs.autoLevelEnabled = true;

				// Forzar el estimador de ancho de banda a un valor alto (ejemplo: 5 Mbps)
				if (vhs.bandwidthEstimator && typeof vhs.bandwidthEstimator.sample === 'function') {
					vhs.bandwidthEstimator.sample(5_000_000, 1000); // 5 Mbps en 1s
				}

				updateMenuHighlight();
				this.renderer.setStyle(menu, 'display', 'none');
			});
			this.renderer.appendChild(menu, autoItem);

			Array.from(added)
				.sort((a: number, b: number) => b - a)
				.forEach((height) => {
					const item: HTMLDivElement = this.renderer.createElement('div');
					this.renderer.setProperty(item, 'textContent', `${height}p`);
					this.renderer.setAttribute(item, 'data-quality', String(height));
					this.renderer.listen(item, 'click', () => {
						currentSelection = `${height}`;
						for (const level of qualityLevels) {
							level.enabled = level.height === height;
						}
						if (vhs?.autoLevelEnabled !== undefined) {
							vhs.autoLevelEnabled = false;
						}
						const player = this.player;
						const originalTime = player?.currentTime();
						const buffered = player?.buffered();
						let seeked = false;
						let jump: number | null = null;

						if (buffered?.length && originalTime) {
							for (let i = 0; i < buffered.length; i++) {
								const start = buffered.start(i);
								const end = buffered.end(i);
								if (originalTime >= start && originalTime <= end) {
									const duration = player?.duration();
									jump = end + 0.05;
									if (duration && jump !== null && jump >= duration) {
										jump = start > 0.05 ? start - 0.05 : 0;
									}
									if (jump !== null) {
										player?.currentTime(jump);
									}
									seeked = true;
									break;
								}
							}
						}
						if (!seeked && typeof originalTime === 'number') {
							const duration = player?.duration();
							if (duration) {
								jump = originalTime + 0.1 < duration ? originalTime + 0.1 : originalTime - 0.1;
								player?.currentTime(jump);
							}
						}

						// Volver al punto original tras el seek
						if (typeof originalTime === 'number') {
							player?.one('seeked', () => {
								setTimeout(() => {
									player.currentTime(originalTime);
								}, 100); // pequeño retardo para asegurar el cambio de calidad
							});
						}

						updateMenuHighlight();
						this.renderer.setStyle(menu, 'display', 'none');
					});
					this.renderer.appendChild(menu, item);
				});

			updateMenuHighlight();
		});

		this.renderer.appendChild(wrapper, button);
		this.renderer.appendChild(wrapper, menu);
		this.renderer.appendChild(controlBar?.el(), wrapper);

		if (seekBar) {
			seekBar.on('contextmenu', (event: MouseEvent) => {
				event.preventDefault();
				const rect = seekBar.el().getBoundingClientRect();
				const clickPosition = event.clientX - rect.left;
				const clickRatio = clickPosition / rect.width;
				const duration = this.player?.duration?.();
				if (duration) {
					const timeInSeconds = clickRatio * duration;
					this.muestraCortina(event.clientX, event.clientY, timeInSeconds);
				}
			});
		}

		this.loading.set(false);
	}

	ngOnDestroy(): void {
		this.subscription.unsubscribe();
		this.player?.dispose();
		this.player = null;
	}

	navega(clase: Clase) {
		this.router.navigate(['repro/' + this.idCurso + '/' + clase.idClase]);
	}

	cambiaVista(vista: number) {
		this.vista.set(vista);
	}

	// Función para mostrar la cortina en la posición del clic
	private muestraCortina(x: number, y: number, timeInSeconds: number) {
		this.contextMenu.set({ x, y: y + (globalThis.window?.scrollY || 0), time: timeInSeconds });
	}

	clickPregunta() {
		if (this.contextMenu()) {
			this.cambiaVista(1);
			this.chatComponent()!.creaPregunta(this.idClase, this.contextMenu()!.time);
			this.contextMenu.set(null);
		}
	}

	async esperarChatComponent() {
		this.preguntasGuardadas.forEach((marcador) => (marcador as HTMLElement).remove());
		this.preguntasGuardadas.clear();

		const player = this.player;
		if (!player) return;
		let retries = 0;
		while (!this.chatComponent()?.chat() && retries < 30000) {
			await new Promise((resolve) => setTimeout(resolve, 500)); // Espera 0.1 segundos
			retries++;
		}
		if (!this.chatComponent()?.chat()) return;
		// Ejecutar el código después de verificar que `chat` está definido
		const claseChat: ClaseChat | undefined = this.chatComponent()
			?.chat()
			?.clases.find((clase) => clase.idClase == this.idClase);
		if (claseChat) {
			const duration: number | undefined = player.duration();

			const seekBar = player.getChild('ControlBar')?.getChild('ProgressControl')?.getChild('SeekBar');
			if (!seekBar) return;
			const rect = seekBar.el().getBoundingClientRect();

			for (const preg of claseChat.mensajes) {
				if (!preg.pregunta) {
					console.log('!!no pregunta!!');
					continue;
				} // saltar mensajes sin tiempo de pregunta

				const preguntaTime = preg.pregunta;

				//if (!duration || preguntaTime > duration) continue;
				if (!duration) {
					console.log('No duration');
					continue;
				}

				if (preguntaTime > duration) {
					continue;
				}

				const clickRatio = preguntaTime / duration;

				const preguntaPosX = rect.width * clickRatio;

				// Crear marcador
				const marcador: HTMLDivElement = this.renderer.createElement('div');
				this.renderer.setStyle(marcador, 'position', 'absolute');
				this.renderer.setStyle(marcador, 'left', `${preguntaPosX}px`);
				this.renderer.setStyle(marcador, 'top', '-100%');
				this.renderer.setStyle(marcador, 'width', '4px');
				this.renderer.setStyle(marcador, 'height', '300%');
				this.renderer.setStyle(marcador, 'zIndex', '10');
				this.renderer.setStyle(marcador, 'backgroundColor', '#eab308');

				this.renderer.listen(marcador, 'mouseover', (event: MouseEvent) => {
					this.hoveredMarker.set({
						message: preg.mensaje ?? '',
						x: event.clientX,
						y: event.clientY + 20,
						idMensaje: preg.idMensaje ?? '',
					});
				});

				this.renderer.listen(marcador, 'mouseout', () => {
					setTimeout(() => {
						this.hoveredMarker.set(null);
					}, 1000);
				});

				this.renderer.appendChild(seekBar.el(), marcador);
				this.preguntasGuardadas.add(marcador);
			}
		}
	}

	private normalizarProgress(rawProgress: unknown): Set<number> {
		const resultado = new Set<number>();

		if (rawProgress instanceof Set) {
			for (const item of rawProgress as Set<unknown>) {
				const num = Number(item);
				if (Number.isFinite(num)) {
					resultado.add(num);
				}
			}
			return resultado;
		}

		if (Array.isArray(rawProgress)) {
			for (const item of rawProgress as unknown[]) {
				const num = Number(item);
				if (Number.isFinite(num)) {
					resultado.add(num);
				}
			}
		}

		return resultado;
	}

	private registraProgreso() {
		const player = this.player;
		if (!player) return;

		const seekBarEl = player.getChild('ControlBar')?.getChild('ProgressControl')?.getChild('SeekBar')?.el() as HTMLElement | undefined;
		if (!seekBarEl) return;

		const duration = player.duration();
		if (duration === undefined || !Number.isFinite(duration) || duration <= 0) return;

		const playProgressEl = player.getChild('ControlBar')?.getChild('ProgressControl')?.getChild('SeekBar')?.getChild('PlayProgressBar')?.el() as HTMLElement | undefined;
		if (playProgressEl) {
			this.renderer.setStyle(playProgressEl, 'background', 'transparent');
			this.renderer.setStyle(playProgressEl, 'box-shadow', 'none');
		}

		this.segmentosMarcadosLive.forEach((marcador) => marcador.remove());
		this.segmentosMarcadosLive.clear();

		const played = player.played();
		if (!played || played.length === 0) return;

		const nuevosSegmentos: number[] = [];

		for (let rangeIndex = 0; rangeIndex < played.length; rangeIndex++) {
			const start = Math.max(0, Math.min(duration, played.start(rangeIndex)));
			const end = Math.max(0, Math.min(duration, played.end(rangeIndex)));
			if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) continue;

			const firstSegment = Math.floor(start / 2);
			const lastSegmentExclusive = Math.ceil(end / 2);

			const clases = this.statusCurso()?.clases;
			let rawProgress: unknown;
			if (clases) {
				for (const statusClase of clases) {
					if (statusClase.idClase === this.idClase) {
						rawProgress = statusClase.progress;
						break;
					}
				}
			}

			const vistos = this.normalizarProgress(rawProgress);

			for (let segmentIndex = firstSegment; segmentIndex < lastSegmentExclusive; segmentIndex++) {
				if (!vistos.has(segmentIndex)) {
					nuevosSegmentos.push(segmentIndex);
				}
			}

			const marcador: HTMLDivElement = this.renderer.createElement('div');
			this.renderer.addClass(marcador, 'segment-marker-live');
			this.renderer.setStyle(marcador, 'position', 'absolute');
			this.renderer.setStyle(marcador, 'left', `${(start / duration) * 100}%`);
			this.renderer.setStyle(marcador, 'width', `${((end - start) / duration) * 100}%`);
			this.renderer.setStyle(marcador, 'top', '0');
			this.renderer.setStyle(marcador, 'height', '100%');
			this.renderer.setStyle(marcador, 'background-color', '#193cb8');
			this.renderer.setStyle(marcador, 'border', 'none');
			this.renderer.setStyle(marcador, 'outline', 'none');
			this.renderer.setStyle(marcador, 'box-shadow', 'none');
			this.renderer.setStyle(marcador, 'box-sizing', 'border-box');
			this.renderer.setStyle(marcador, 'opacity', '0.75');
			this.renderer.setStyle(marcador, 'pointer-events', 'none');

			this.renderer.appendChild(seekBarEl, marcador);
			this.segmentosMarcadosLive.add(marcador);
		}

		if (nuevosSegmentos.length === 0) return;

		const uniqueNuevos = Array.from(new Set(nuevosSegmentos));

		// 1. Actualizar signal de forma inmutable para disparar computed/effect y color
		this.statusCurso.update((actual) => {
			if (!actual?.clases) return actual;

			const nuevoSetClases = new Set(actual.clases);
			let cambiado = false;

			for (const clase of actual.clases) {
				if (clase.idClase !== this.idClase) continue;

				cambiado = true;
				nuevoSetClases.delete(clase);

				const nuevoProgress = this.normalizarProgress(clase.progress);
				for (const seg of uniqueNuevos) {
					nuevoProgress.add(seg);
				}

				const completed = clase.completed || (clase.totalSegments > 0 && nuevoProgress.size >= clase.totalSegments);

				nuevoSetClases.add({
					...clase,
					progress: nuevoProgress,
					completed,
				});
				break;
			}

			return cambiado ? { ...actual, clases: nuevoSetClases } : actual;
		});

		// 2. Persistir en backend cada segmento nuevo
		for (const segmentIndex of uniqueNuevos) {
			this.streamingService
				.registrarProgreso(this.idCurso, this.idClase, segmentIndex)
				.pipe(take(1))
				.subscribe({
					error: (err) => console.error('Error al registrar progreso:', err),
				});
		}
	}

	marcarPartesVistas() {
		let segmentReported;

		const clases = this.statusCurso()?.clases;
		if (clases) {
			for (const statusClase of clases) {
				if (statusClase.idClase === this.idClase) {
					segmentReported = statusClase.progress;
					break;
				}
			}
		}

		if (!segmentReported) return;
		this.segmentosMarcados.forEach((marcador) => (marcador as HTMLElement).remove());
		this.segmentosMarcados.clear();

		const player = this.player;
		const duration = player?.duration();
		if (!player || typeof duration !== 'number' || !Number.isFinite(duration) || duration <= 0) {
			return;
		}

		const seekBarEl = player.getChild('ControlBar')?.getChild('ProgressControl')?.getChild('SeekBar')?.el() as HTMLElement | undefined;

		if (!seekBarEl) return;

		for (const segment of segmentReported) {
			const startSec = segment * 2;
			if (startSec >= duration) continue;

			const segDuration = Math.min(2, duration - startSec);
			const leftPct = (startSec / duration) * 100;
			const widthPct = (segDuration / duration) * 100;

			const marcador: HTMLDivElement = this.renderer.createElement('div');
			marcador.id = 'old';
			this.renderer.setStyle(marcador, 'position', 'absolute');
			this.renderer.setStyle(marcador, 'left', `${leftPct}%`);
			this.renderer.setStyle(marcador, 'width', `${widthPct}%`);
			this.renderer.setStyle(marcador, 'top', '0');
			this.renderer.setStyle(marcador, 'height', '100%');
			this.renderer.setStyle(marcador, 'background-color', '#193cb8');
			this.renderer.setStyle(marcador, 'opacity', '0.75');

			this.renderer.appendChild(seekBarEl, marcador);
			this.segmentosMarcados.add(marcador);
		}
	}

	/* getColorClase(idClase: number): { color: string } | undefined {
		const statusClase = this.statusCurso()?.clases ? Array.from(this.statusCurso()!.clases).find((clase) => clase.idClase === idClase) : undefined;
		if (!statusClase) {
			return;
		}

		const progress = new Set<number>(Array.isArray(statusClase.progress) ? statusClase.progress : []);

		if (statusClase.completed) {
			return { color: '#a855f7' };
		}

		const totalSegments = statusClase.totalSegments ?? 0;
		//const vistos = statusClase.progress instanceof Set ? statusClase.progress.size : Number(statusClase.progress ?? 0);

		if (totalSegments <= 0 && progress.size <= 0) {
			//return { color: '#000000' };
			return { color: '#a855f7' };
		}

		if (totalSegments <= 0 || progress.size <= 0) {
			return { color: '#000000' };
		}

		const ratio = Math.min(1, Math.max(0, progress.size / totalSegments));
		const porcentaje = ratio * 100;

		if (porcentaje >= 100) {
			return { color: '#a855f7' };
		}

		const clamped = Math.min(99, Math.max(1, porcentaje));
		const factor = (clamped - 1) / 98;

		const r = Math.round(factor * 220);
		const g = Math.round(factor * 38);
		const b = Math.round(factor * 38);

		return { color: `rgb(${r}, ${g}, ${b})` };
	} */

	// Mapa reactivo: solo se recalcula cuando cambia statusCurso()
	colorPorClase = computed<Record<number, string>>(() => {
		const curso = this.statusCurso();
		const mapa: Record<number, string> = {};

		if (!curso?.clases) {
			return mapa;
		}

		const clases = Array.isArray(curso.clases) ? curso.clases : Array.from(curso.clases);

		for (const clase of clases) {
			mapa[clase.idClase] = this.calcularEstiloClase(clase).color;
		}

		return mapa;
	});

	private calcularEstiloClase(statusClase: StatusClase): { color: string } {
		if (statusClase.completed) {
			return { color: '#a855f7' };
		}

		const totalSegments = statusClase.totalSegments ?? 0;
		const rawProgress: unknown = statusClase.progress;

		let vistos = 0;
		if (rawProgress instanceof Set) {
			vistos = rawProgress.size;
		} else if (Array.isArray(rawProgress)) {
			vistos = new Set(rawProgress).size;
		} else if (typeof rawProgress === 'number') {
			vistos = rawProgress;
		}

		if (totalSegments <= 0 && vistos <= 0) {
			//return { color: '#000000' };
			return { color: '#a855f7' };
		}

		if (totalSegments <= 0 || vistos <= 0) {
			return { color: '#000000' };
		}

		const porcentaje = Math.min(100, Math.max(0, (vistos / totalSegments) * 100));
		if (porcentaje >= 100) {
			return { color: '#a855f7' };
		}

		const clamped = Math.min(99, Math.max(1, porcentaje));
		const factor = (clamped - 1) / 98;

		const r = Math.round(factor * 220);
		const g = Math.round(factor * 38);
		const b = Math.round(factor * 38);

		return { color: `rgb(${r}, ${g}, ${b})` };
	}
}

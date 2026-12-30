import { ElementRef, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router } from '@angular/router';
import { of, throwError } from 'rxjs';
import { CursoChat } from '../../../models/CursoChat';
import { MensajeChat } from '../../../models/MensajeChat';
import { ChatService } from '../../../services/chat.service';
import { LoginService } from '../../../services/login.service';
import { ChatComponent } from './chat.component';

describe('ChatComponent', () => {
	let component: ChatComponent;
	let fixture: ComponentFixture<ChatComponent>;
	let chatServiceSpy: jasmine.SpyObj<ChatService>;
	let loginServiceSpy: jasmine.SpyObj<LoginService>;
	let routerSpy: jasmine.SpyObj<Router>;

	beforeEach(async () => {
		const cSpy = jasmine.createSpyObj('ChatService', ['mensajeLeido', 'getChat', 'enviarMensaje']);
		cSpy.getChat.and.returnValue(of({ idCurso: 5, clases: [], mensajes: [] } as unknown as CursoChat));
		const lSpy = jasmine.createSpyObj('LoginService', [], {
			usuario: { idUsuario: 1, nombreUsuario: 'User' },
		});
		const rSpy = jasmine.createSpyObj('Router', ['navigate']);
		const routeMock = {
			paramMap: of(
				new Map([
					['idCurso', '5'],
					['idMensaje', 'm1'],
				]),
			),
		};

		await TestBed.configureTestingModule({
			imports: [ChatComponent],
			providers: [
				{ provide: ChatService, useValue: cSpy },
				{ provide: LoginService, useValue: lSpy },
				{ provide: Router, useValue: rSpy },
				{ provide: ActivatedRoute, useValue: routeMock },
			],
		}).compileComponents();

		chatServiceSpy = TestBed.inject(ChatService) as jasmine.SpyObj<ChatService>;
		loginServiceSpy = TestBed.inject(LoginService) as jasmine.SpyObj<LoginService>;
		routerSpy = TestBed.inject(Router) as jasmine.SpyObj<Router>;

		fixture = TestBed.createComponent(ChatComponent);
		component = fixture.componentInstance;
		fixture.detectChanges();
	});

	it('should create', () => {
		expect(component).toBeTruthy();
	});

	it('should handle getChat error gracefully', async () => {
		TestBed.resetTestingModule();
		const cSpy = jasmine.createSpyObj('ChatService', ['mensajeLeido', 'getChat', 'enviarMensaje']);
		cSpy.getChat.and.returnValue(throwError(() => new Error('Chat error')));
		const lSpy = jasmine.createSpyObj('LoginService', [], { usuario: { idUsuario: 1 } });
		const rSpy = jasmine.createSpyObj('Router', ['navigate']);
		const routeMock = { paramMap: of(new Map([['idCurso', '5']])) };

		spyOn(console, 'error');

		await TestBed.configureTestingModule({
			imports: [ChatComponent],
			providers: [
				{ provide: ChatService, useValue: cSpy },
				{ provide: LoginService, useValue: lSpy },
				{ provide: Router, useValue: rSpy },
				{ provide: ActivatedRoute, useValue: routeMock },
			],
		}).compileComponents();

		const f2 = TestBed.createComponent(ChatComponent);
		f2.componentRef.setInput('idCurso', 5);
		f2.detectChanges();

		expect(console.error).toHaveBeenCalledWith('Error en recibir el chat: Chat error');
	});

	it('should handle null idCurso case', async () => {
		TestBed.resetTestingModule();
		const cSpy = jasmine.createSpyObj('ChatService', ['mensajeLeido', 'getChat']);
		const lSpy = jasmine.createSpyObj('LoginService', [], { usuario: null });
		const rSpy = jasmine.createSpyObj('Router', ['navigate']);
		const routeMock = { paramMap: of(new Map()) };

		spyOn(console, 'error');

		await TestBed.configureTestingModule({
			imports: [ChatComponent],
			providers: [
				{ provide: ChatService, useValue: cSpy },
				{ provide: LoginService, useValue: lSpy },
				{ provide: Router, useValue: rSpy },
				{ provide: ActivatedRoute, useValue: routeMock },
			],
		}).compileComponents();

		const f3 = TestBed.createComponent(ChatComponent);
		f3.detectChanges();

		expect(console.error).toHaveBeenCalledWith('El curso es nulo o inválido');
	});

	it('should call ngOnDestroy and clean up', () => {
		component.ngOnDestroy();
		expect(component.idCurso()).toBeNull();
		expect(component.chat()).toBeNull();
		expect(component.respuesta()).toBeNull();
	});

	it('should toggle abreChatClase', () => {
		expect(component.claseAbiertaId()).toBeNull();
		component.abreChatClase(10);
		expect(component.claseAbiertaId()).toBe(10);
		component.abreChatClase(10);
		expect(component.claseAbiertaId()).toBeNull();
	});

	it('should scroll to the corresponding input when starting a reply', () => {
		spyOn(window, 'requestAnimationFrame').and.callFake((callback: FrameRequestCallback) => {
			callback(0);
			return 0;
		});

		const mainInput = fixture.nativeElement.querySelector('#mex') as HTMLInputElement;
		spyOn(mainInput, 'scrollIntoView');
		spyOn(mainInput, 'focus');

		component.respuesta.set({ idMensaje: 'm1' } as MensajeChat);
		fixture.detectChanges();

		expect(mainInput.scrollIntoView).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' });
		expect(mainInput.focus).toHaveBeenCalledWith({ preventScroll: true });

		component.respuesta.set(null);
		component.chat.set({
			idCurso: 5,
			clases: [{ idClase: 10, mensajes: [{ idMensaje: 'mc1' }] }],
			mensajes: [],
		} as unknown as CursoChat);
		component.abreChatClase(10);
		fixture.detectChanges();

		const classInput = fixture.nativeElement.querySelector('#mexc-10') as HTMLInputElement;
		spyOn(classInput, 'scrollIntoView');
		spyOn(classInput, 'focus');

		component.respuestaClase.set({ idMensaje: 'mc1' } as MensajeChat);
		fixture.detectChanges();

		expect(classInput.scrollIntoView).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' });
		expect(classInput.focus).toHaveBeenCalledWith({ preventScroll: true });
	});

	it('should create pregunta and set placeholder', () => {
		const mockInput = document.createElement('input');
		mockInput.id = 'mexc-10';
		(component as any).mexcInputs = signal([new ElementRef(mockInput)]);

		component.creaPregunta(10, 95);

		expect(component.pregunta()).toEqual({ minute: 1, second: 35 });
		expect(component.claseAbiertaId()).toBe(10);
		expect(mockInput.placeholder).toBe('Haz una pregunta en 1:35');
	});

	it('should cierraPregunta and reset placeholder', () => {
		const mockInput = document.createElement('input');
		mockInput.id = 'mexc-10';
		mockInput.placeholder = 'Algo';
		(component as any).mexcInputs = signal([new ElementRef(mockInput)]);

		component.cierraPregunta(10);

		expect(component.pregunta()).toBeNull();
		expect(mockInput.placeholder).toBe('Escribe tu mensaje en la clase...');
	});

	it('should navigate to video with and without momento', () => {
		component.navegaAlVideo(5, 10, 45);
		expect(routerSpy.navigate).toHaveBeenCalledWith(['/repro', 1, 5, 10], { queryParams: { momento: 45 } });

		component.navegaAlVideo(5, 10);
		expect(routerSpy.navigate).toHaveBeenCalledWith(['/repro', 1, 5, 10]);
	});

	it('should send message for top level chat', () => {
		fixture.componentRef.setInput('idCurso', 5);
		const mockInput = document.createElement('input');
		mockInput.value = 'Hola mundo';
		(component as any).mexInput = signal(new ElementRef(mockInput));
		component.respuesta.set({ idMensaje: 'r1' } as MensajeChat);

		component.enviarMensaje();

		expect(chatServiceSpy.enviarMensaje).toHaveBeenCalledWith(5, 0, 'Hola mundo', 'r1', null);
		expect(mockInput.value).toBe('');
		expect(component.respuesta()).toBeNull();
	});

	it('should send message for class chat', () => {
		fixture.componentRef.setInput('idCurso', 5);
		const mockInput = document.createElement('input');
		mockInput.id = 'mexc-10';
		mockInput.value = 'Hola clase';
		(component as any).mexcInputs = signal([new ElementRef(mockInput)]);
		component.respuestaClase.set({ idMensaje: 'rc1' } as MensajeChat);

		component.enviarMensaje(10);

		expect(chatServiceSpy.enviarMensaje).toHaveBeenCalledWith(5, 10, 'Hola clase', 'rc1', null);
		expect(mockInput.value).toBe('');
		expect(component.respuestaClase()).toBeNull();
	});

	it('should log error if sending message with null idCurso', () => {
		fixture.componentRef.setInput('idCurso', null);
		spyOn(console, 'error');
		component.enviarMensaje();
		expect(console.error).toHaveBeenCalledWith('El curso es null o inválido');
	});

	it('should scrollToMessage in top level messages', () => {
		const mockEl = document.createElement('div');
		mockEl.id = 'mex-m1';
		spyOn(mockEl, 'scrollIntoView');
		spyOn(mockEl, 'focus');
		(component as any).mexElements = signal([new ElementRef(mockEl)]);

		component.scrollToMessage('m1');
		expect(mockEl.scrollIntoView).toHaveBeenCalled();
		expect(mockEl.focus).toHaveBeenCalled();
	});

	it('should open the class before scrolling to a class message', () => {
		spyOn(window, 'requestAnimationFrame').and.callFake((callback: FrameRequestCallback) => {
			callback(0);
			return 0;
		});
		const mockEl = document.createElement('div');
		mockEl.id = 'mex-m2';
		spyOn(mockEl, 'scrollIntoView');
		(component as any).mexElements = signal([new ElementRef(mockEl)]);
		component.chat.set({
			idCurso: 5,
			clases: [{ idClase: 10, mensajes: [{ idMensaje: 'm2' }] }],
			mensajes: [],
		} as unknown as CursoChat);

		component.scrollToMessage('m2');

		expect(component.claseAbiertaId()).toBe(10);
		expect(mockEl.scrollIntoView).toHaveBeenCalledWith({ behavior: 'smooth', block: 'center' });
	});

	it('should scrollToMessage in class messages by opening class chat', async () => {
		const mockEl = document.createElement('div');
		mockEl.id = 'mex-m2';
		spyOn(mockEl, 'scrollIntoView');
		spyOn(mockEl, 'focus');
		(component as any).mexElements = signal([]);

		component.chat.set({
			idCurso: 5,
			clases: [{ idClase: 10, mensajes: [{ idMensaje: 'm2' }] }],
			mensajes: [],
		} as any);

		component.scrollToMessage('m2');
		(component as any).mexElements = signal([new ElementRef(mockEl)]);
		await new Promise((resolve) => setTimeout(resolve, 150));

		expect(component.claseAbiertaId()).toBe(10);
		expect(mockEl.scrollIntoView).toHaveBeenCalled();
		expect(mockEl.focus).toHaveBeenCalled();
	});

	it('should send message with reply (respuesta) for top level chat', () => {
		fixture.componentRef.setInput('idCurso', 5);
		const mockInput = document.createElement('input');
		mockInput.value = 'Respuesta hilo';
		(component as any).mexInput = signal(new ElementRef(mockInput));
		component.respuesta.set({ idMensaje: 'parent1' } as MensajeChat);

		component.enviarMensaje();

		expect(chatServiceSpy.enviarMensaje).toHaveBeenCalledWith(5, 0, 'Respuesta hilo', 'parent1', null);
		expect(component.respuesta()).toBeNull();
	});
});

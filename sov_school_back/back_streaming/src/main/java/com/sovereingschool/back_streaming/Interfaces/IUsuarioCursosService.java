package com.sovereingschool.back_streaming.Interfaces;

import com.sovereingschool.back_common.Exceptions.InternalServerException;
import com.sovereingschool.back_common.Models.Clase;
import com.sovereingschool.back_common.Models.Curso;
import com.sovereingschool.back_common.Models.Usuario;
import com.sovereingschool.back_streaming.DTOs.CursoUsusarioDTO;

public interface IUsuarioCursosService {

    public void actualizarCursoStream(Curso curso) throws InternalServerException;

    public boolean addClase(Long idCurso, Clase clase);

    public String addNuevoUsuario(Usuario usuario) throws InternalServerException;

    public boolean deleteClase(Long idCurso, Long idClase);

    public boolean deleteCurso(Long id);

    public boolean deleteUsuarioCursos(Long idUsuario);

    public String getClase(Long idUsuario, Long idCurso, Long idClase) throws InternalServerException;

    public CursoUsusarioDTO getStatus(Long idUsuario, Long idCurso) throws InternalServerException;

    public void syncUserCourses();
}

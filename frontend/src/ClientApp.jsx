import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import {
  cancelarCita,
  consultarDiasDisponibles,
  consultarHuecosDisponibles,
  consultarMisCitas,
  reservarCita,
} from './services/citas'
import { enviarMensajeChat } from './services/chat'
import './ClientApp.css'

const ZONA = 'Europe/Madrid'
const FORMATO_DIA = new Intl.DateTimeFormat('es-ES', {
  timeZone: ZONA,
  weekday: 'long',
  day: 'numeric',
  month: 'long',
  year: 'numeric',
})
const FORMATO_HORA = new Intl.DateTimeFormat('es-ES', {
  timeZone: ZONA,
  hour: '2-digit',
  minute: '2-digit',
})
const FORMATO_DIA_CITA = new Intl.DateTimeFormat('es-ES', {
  timeZone: ZONA,
  weekday: 'long',
  day: 'numeric',
  month: 'long',
})

function fechaMadrid() {
  const partes = new Intl.DateTimeFormat('en-CA', {
    timeZone: ZONA,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(new Date())
  const parte = (tipo) => partes.find((item) => item.type === tipo)?.value
  return `${parte('year')}-${parte('month')}-${parte('day')}`
}

function mesMadrid() {
  return fechaMadrid().slice(0, 7)
}

function formatoMes(mes) {
  const [year, month] = mes.split('-').map(Number)
  return new Intl.DateTimeFormat('es-ES', { month: 'long', year: 'numeric' })
    .format(new Date(year, month - 1, 1))
}

function formatoFechaHora(value) {
  return `${FORMATO_DIA.format(new Date(value))} · ${FORMATO_HORA.format(new Date(value))}`
}

function claveFechaHoraMadrid(value) {
  const partes = new Intl.DateTimeFormat('en-GB', {
    timeZone: ZONA,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(new Date(value))
  const parte = (tipo) => partes.find((item) => item.type === tipo)?.value
  return `${parte('year')}-${parte('month')}-${parte('day')}T${parte('hour')}:${parte('minute')}`
}

function formatoCitaConfirmada(value) {
  return `${FORMATO_DIA_CITA.format(new Date(value))} · ${FORMATO_HORA.format(new Date(value))}`
}

function fechaAlMediodiaUtc(fecha) {
  return new Date(`${fecha}T12:00:00Z`)
}

function iniciales(profile) {
  return `${profile?.nombre?.[0] || ''}${profile?.apellidos?.[0] || ''}`.toUpperCase() || 'C'
}

function mensajeBienvenida() {
  return {
    id: 'welcome',
    rol: 'ASSISTANT',
    texto: '¡Hola! Puedo consultar tus citas y la disponibilidad de la barbería. ¿Qué necesitas saber?',
  }
}

function ClientApp({ profile, onLogout, onSaveProfile, authError, onThemeChange }) {
  const [view, setView] = useState('chat')
  const [chatMessages, setChatMessages] = useState(() => [mensajeBienvenida()])
  const [chatDraft, setChatDraft] = useState('')
  const [chatSending, setChatSending] = useState(false)
  const [chatActionMessageId, setChatActionMessageId] = useState(null)
  const [chatError, setChatError] = useState('')
  const [profileDraft, setProfileDraft] = useState(() => ({
    nombre: profile?.nombre || '',
    apellidos: profile?.apellidos || '',
    telefono: profile?.telefono || '',
  }))
  const [profileSaving, setProfileSaving] = useState(false)
  const [menuOpen, setMenuOpen] = useState(false)
  const [month, setMonth] = useState(mesMadrid)
  const [selectedDate, setSelectedDate] = useState('')
  const [availableDates, setAvailableDates] = useState(new Set())
  const [slots, setSlots] = useState([])
  const [appointments, setAppointments] = useState({ actual: null, historial: [] })
  const [loadingAppointments, setLoadingAppointments] = useState(true)
  const [loadingCalendar, setLoadingCalendar] = useState(false)
  const [loadingSlots, setLoadingSlots] = useState(false)
  const [calendarRevision, setCalendarRevision] = useState(0)
  const [error, setError] = useState('')
  const [toast, setToast] = useState('')
  const [modal, setModal] = useState(null)
  const [submitting, setSubmitting] = useState(false)
  const chatEndRef = useRef(null)
  const chatSession = useRef(0)
  const chatActionBusy = useRef(false)

  const today = fechaMadrid()
  const displayError = error || authError
  const [year, monthNumber] = month.split('-').map(Number)
  const firstDay = new Date(year, monthNumber - 1, 1)
  const dayCount = new Date(year, monthNumber, 0).getDate()
  const firstWeekday = (firstDay.getDay() + 6) % 7
  const days = useMemo(() => Array.from({ length: dayCount }, (_, index) => index + 1), [dayCount])

  const fetchAppointments = useCallback(() => consultarMisCitas(), [])

  const loadAppointments = useCallback(async () => {
    try {
      setAppointments(await fetchAppointments())
      setError('')
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setLoadingAppointments(false)
    }
  }, [fetchAppointments])

  useEffect(() => {
    let active = true
    fetchAppointments()
      .then((result) => {
        if (active) {
          setAppointments(result)
          setError('')
        }
      })
      .catch((requestError) => {
        if (active) setError(requestError.message)
      })
      .finally(() => {
        if (active) setLoadingAppointments(false)
      })
    return () => {
      active = false
    }
  }, [fetchAppointments])

  useEffect(() => {
    if (!toast) return undefined
    const timer = window.setTimeout(() => setToast(''), 2600)
    return () => window.clearTimeout(timer)
  }, [toast])

  useEffect(() => {
    chatEndRef.current?.scrollIntoView({ behavior: 'smooth', block: 'end' })
  }, [chatMessages, chatSending])

  useEffect(() => {
    if (view !== 'calendar') return undefined
    let active = true
    consultarDiasDisponibles(month)
      .then((dates) => {
        if (active) setAvailableDates(new Set(dates))
      })
      .catch((requestError) => {
        if (active) setError(requestError.message)
      })
      .finally(() => {
        if (active) setLoadingCalendar(false)
      })
    return () => {
      active = false
    }
  }, [view, month, calendarRevision])

  useEffect(() => {
    if (view !== 'calendar' || !selectedDate) return undefined
    let active = true
    consultarHuecosDisponibles(selectedDate)
      .then((times) => {
        if (active) setSlots(times)
      })
      .catch((requestError) => {
        if (active) setError(requestError.message)
      })
      .finally(() => {
        if (active) setLoadingSlots(false)
      })
    return () => {
      active = false
    }
  }, [view, selectedDate, calendarRevision])

  function showView(nextView) {
    setView(nextView)
    setMenuOpen(false)
    setError('')
    if (nextView === 'calendar') {
      setMonth(mesMadrid())
      setSelectedDate('')
      setSlots([])
      if (view !== 'calendar' || month !== mesMadrid()) setLoadingCalendar(true)
    }
  }

  function iniciarNuevaSesion() {
    chatSession.current += 1
    setChatMessages([mensajeBienvenida()])
    setChatDraft('')
    setChatError('')
    setChatSending(false)
    setChatActionMessageId(chatActionBusy.current ? 'pending' : null)
    showView('chat')
  }

  function editarPerfil() {
    setProfileDraft({
      nombre: profile?.nombre || '',
      apellidos: profile?.apellidos || '',
      telefono: profile?.telefono || '',
    })
    showView('profile')
  }

  async function guardarPerfil(event) {
    event.preventDefault()
    const telefono = profileDraft.telefono.trim()
    if (!/^[0-9]{9}$/.test(telefono)) {
      setToast('Introduce exactamente 9 dígitos, sin prefijo.')
      return
    }
    setProfileSaving(true)
    try {
      if (await onSaveProfile({ ...profileDraft, telefono })) {
        setToast('Perfil actualizado correctamente.')
        setView('chat')
      }
    } finally {
      setProfileSaving(false)
    }
  }

  function changeMonth(offset) {
    const next = new Date(year, monthNumber - 1 + offset, 1)
    setMonth(`${next.getFullYear()}-${String(next.getMonth() + 1).padStart(2, '0')}`)
    setSelectedDate('')
    setSlots([])
    setLoadingCalendar(true)
  }

  async function sendChatMessage(event) {
    event.preventDefault()
    const texto = chatDraft.trim()
    if (!texto || chatSending) return

    const sesion = chatSession.current
    const mensajeUsuario = { id: `${Date.now()}-user`, rol: 'USER', texto }
    const conversacion = [...chatMessages, mensajeUsuario]
    setChatMessages(conversacion)
    setChatDraft('')
    setChatError('')
    setChatSending(true)

    try {
      const resultado = await enviarMensajeChat(
        conversacion.slice(-10).map(({ rol, texto: contenido }) => ({ rol, texto: contenido })),
      )
      if (sesion !== chatSession.current) return
      setChatMessages((mensajes) => [
        ...mensajes,
        {
          id: `${Date.now()}-assistant`,
          rol: 'ASSISTANT',
          texto: resultado.respuesta,
          confirmacion: resultado.confirmacionPendiente,
        },
      ])
    } catch (requestError) {
      if (sesion !== chatSession.current) return
      setChatMessages((mensajes) => mensajes.filter((mensaje) => mensaje.id !== mensajeUsuario.id))
      setChatDraft(texto)
      setChatError(requestError.message)
    } finally {
      if (sesion === chatSession.current) setChatSending(false)
    }
  }

  async function confirmarAccionChat(messageId, confirmacion) {
    if (chatActionBusy.current) return
    chatActionBusy.current = true
    const sesion = chatSession.current
    setChatActionMessageId(messageId)
    setChatError('')

    try {
      if (confirmacion.tipo === 'RESERVA') {
        const [fecha, hora] = confirmacion.id.split('T')
        if (!fecha || !hora) throw new Error('La propuesta de reserva no es válida.')
        await reservarCita(fecha, hora)
      } else if (confirmacion.tipo === 'CANCELACION') {
        const citasActualizadas = await consultarMisCitas()
        const citaObjetivo = citasActualizadas.actual
        if (!citaObjetivo
          || !citaObjetivo.cancelable
          || claveFechaHoraMadrid(citaObjetivo.inicio) !== confirmacion.id) {
          throw new Error('Esa cita ya no está disponible para cancelar. Actualiza tus citas e inténtalo de nuevo.')
        }
        await cancelarCita(citaObjetivo.id)
      } else {
        throw new Error('No se reconoce la acción propuesta.')
      }

      const resultado = confirmacion.tipo === 'RESERVA'
        ? 'La cita se ha reservado correctamente.'
        : 'La cita se ha cancelado correctamente.'
      if (sesion === chatSession.current) {
        setChatMessages((mensajes) => mensajes.map((mensaje) => (
          mensaje.id === messageId
            ? {
              ...mensaje,
              confirmacion: null,
              texto: `${mensaje.texto}\n\n${resultado}`,
            }
            : mensaje
        )))
        setToast(resultado)
      }
      setCalendarRevision((revision) => revision + 1)
      setLoadingAppointments(true)
      await loadAppointments()
    } catch (requestError) {
      if (sesion === chatSession.current) setChatError(requestError.message)
    } finally {
      chatActionBusy.current = false
      setChatActionMessageId(null)
    }
  }

  function rechazarAccionChat(messageId) {
    setChatMessages((mensajes) => mensajes.map((mensaje) => (
      mensaje.id === messageId
        ? {
          ...mensaje,
          confirmacion: null,
          texto: `${mensaje.texto}\n\nDe acuerdo, no he realizado ningún cambio.`,
        }
        : mensaje
    )))
  }

  async function confirmAction() {
    if (!modal) return
    setError('')
    setSubmitting(true)
    try {
      if (modal.type === 'reserve') {
        await reservarCita(selectedDate, modal.time)
        setToast('Cita reservada correctamente.')
        setLoadingAppointments(true)
        setLoadingCalendar(true)
        setLoadingSlots(Boolean(selectedDate))
        setCalendarRevision((revision) => revision + 1)
        await loadAppointments()
      } else {
        await cancelarCita(modal.id)
        setToast('Cita cancelada. Se mantiene en tu historial.')
        setLoadingAppointments(true)
        setLoadingCalendar(true)
        setCalendarRevision((revision) => revision + 1)
        await loadAppointments()
      }
      setModal(null)
    } catch (requestError) {
      setError(requestError.message)
      setModal(null)
    } finally {
      setSubmitting(false)
    }
  }

  const currentMonth = month === mesMadrid()

  return (
    <div className="client">
      <header className="client-header">
        <button
          aria-label={view === 'calendar' ? 'Volver al chat' : 'Iniciar nueva conversación'}
          className="client-icon-button"
          onClick={view === 'calendar' ? () => showView('chat') : iniciarNuevaSesion}
          type="button"
        >
          {view === 'calendar' ? '←' : '+'}
        </button>
        <h1>✂ Barbería Premium</h1>
        <button
          aria-expanded={menuOpen}
          aria-label="Abrir menú de perfil"
          className="client-icon-button client-avatar"
          onClick={() => setMenuOpen((open) => !open)}
          type="button"
        >
          {iniciales(profile)}
        </button>
        {menuOpen && (
          <div className="client-menu">
            <strong>{profile?.nombre} {profile?.apellidos}</strong>
            <span className="client-muted">{profile?.email}</span>
            <button onClick={editarPerfil} type="button">
              <span>Editar perfil</span><span aria-hidden="true">✎</span>
            </button>
            <button onClick={() => showView('calendar')} type="button">
              <span>Agendar cita</span><span aria-hidden="true">📅</span>
            </button>
            <button onClick={onThemeChange} type="button">
              <span>Cambiar tema</span><span aria-hidden="true">◐</span>
            </button>
            <button onClick={onLogout} type="button">
              <span>Cerrar sesión</span><span aria-hidden="true">⎋</span>
            </button>
          </div>
        )}
      </header>

      <div className="client-toolbar">
        <div className="client-sidebar-profile">
          <button
            aria-expanded={menuOpen}
            aria-haspopup="menu"
            className="client-sidebar-profile-button"
            onClick={() => setMenuOpen((open) => !open)}
            type="button"
          >
            <span className="client-sidebar-avatar" aria-hidden="true">{iniciales(profile)}</span>
            <span className="client-sidebar-profile-copy">
              <strong>{profile?.nombre} {profile?.apellidos}</strong>
              <small>{profile?.email}</small>
            </span>
            <span aria-hidden="true">{menuOpen ? '⌃' : '⌄'}</span>
          </button>
          {menuOpen && (
            <div className="client-sidebar-profile-menu" role="menu">
              <button onClick={editarPerfil} role="menuitem" type="button">
                <span>Editar perfil</span><span aria-hidden="true">✎</span>
              </button>
              <button onClick={() => showView('calendar')} role="menuitem" type="button">
                <span>Agendar cita</span><span aria-hidden="true">📅</span>
              </button>
              <button onClick={onThemeChange} role="menuitem" type="button">
                <span>Cambiar tema</span><span aria-hidden="true">◐</span>
              </button>
              <button onClick={onLogout} role="menuitem" type="button">
                <span>Cerrar sesión</span><span aria-hidden="true">⎋</span>
              </button>
            </div>
          )}
        </div>
        <button
          className="client-toolbar-button"
          onClick={() => showView(view === 'appointments' || view === 'history' ? 'chat' : 'appointments')}
          type="button"
        >
          {view === 'appointments' || view === 'history' ? '💬 Chat' : '📅 Mis citas'}
        </button>
        {(view === 'appointments' || view === 'history') && (
          <button
            className="client-toolbar-button"
            onClick={() => showView(view === 'history' ? 'appointments' : 'history')}
            type="button"
          >
            {view === 'history' ? 'Cita actual' : `Ver historial (${appointments.historial.length})`}
          </button>
        )}
      </div>

      {displayError && <p className="client-error" role="alert">{displayError}</p>}

      <main className="client-content">
        {view === 'profile' && (
          <section aria-labelledby="profile-title" className="client-scroll">
            <h2 id="profile-title">Editar perfil</h2>
            <form className="client-profile-form" onSubmit={guardarPerfil}>
              <div className="client-profile-fields">
                <label>
                  Nombre
                  <input
                    autoComplete="given-name"
                    maxLength={100}
                    onChange={(event) => setProfileDraft((draft) => ({ ...draft, nombre: event.target.value }))}
                    required
                    value={profileDraft.nombre}
                  />
                </label>
                <label>
                  Apellidos
                  <input
                    autoComplete="family-name"
                    maxLength={150}
                    onChange={(event) => setProfileDraft((draft) => ({ ...draft, apellidos: event.target.value }))}
                    required
                    value={profileDraft.apellidos}
                  />
                </label>
                <label className="client-profile-phone">
                  Teléfono
                  <input
                    autoComplete="tel"
                    inputMode="numeric"
                    maxLength={9}
                    onChange={(event) => setProfileDraft((draft) => ({ ...draft, telefono: event.target.value }))}
                    pattern="[0-9]{9}"
                    required
                    placeholder="600000000"
                    title="Introduce exactamente 9 dígitos, sin prefijo ni espacios."
                    type="tel"
                    value={profileDraft.telefono}
                  />
                </label>
              </div>
              <div className="client-profile-actions">
                <button className="client-button" disabled={profileSaving} onClick={() => showView('chat')} type="button">
                  Cancelar
                </button>
                <button className="client-primary" disabled={profileSaving} type="submit">
                  {profileSaving ? 'Guardando...' : 'Guardar cambios'}
                </button>
              </div>
            </form>
          </section>
        )}
        {view === 'chat' && (
          <section aria-labelledby="chat-title" className="client-chat">
            <div className="client-chat-heading">
              <h2 id="chat-title">Asistente de hAIr</h2>
              <p>Pregúntame por tus citas o por los horarios disponibles.</p>
            </div>
            <div aria-label="Conversación" aria-live="polite" className="client-chat-messages" role="log">
              {chatMessages.map((message) => (
                <div
                  className={`client-chat-entry ${message.rol === 'USER' ? 'is-user' : 'is-assistant'}`}
                  key={message.id}
                >
                  <p className={`client-chat-message ${message.rol === 'USER' ? 'is-user' : 'is-assistant'}`}>
                    {message.texto}
                  </p>
                  {message.confirmacion && (
                    <div aria-label="Confirmación de acción" className="client-chat-confirmation">
                      <p>{message.confirmacion.resumen}</p>
                      <div className="client-chat-confirm-actions">
                        <button
                          className="client-primary"
                          disabled={chatActionMessageId !== null}
                          onClick={() => confirmarAccionChat(message.id, message.confirmacion)}
                          type="button"
                        >
                          {chatActionMessageId === message.id
                            ? 'Procesando...'
                            : message.confirmacion.tipo === 'RESERVA'
                              ? 'Confirmar reserva'
                              : 'Confirmar cancelación'}
                        </button>
                        <button
                          className="client-button"
                          disabled={chatActionMessageId !== null}
                          onClick={() => rechazarAccionChat(message.id)}
                          type="button"
                        >
                          No hacer cambios
                        </button>
                      </div>
                    </div>
                  )}
                </div>
              ))}
              {chatSending && <p className="client-chat-typing" role="status">Consultando tus datos...</p>}
              <div ref={chatEndRef} />
            </div>
            <form className="client-chat-form" onSubmit={sendChatMessage}>
              <input
                aria-label="Escribe tu pregunta"
                autoComplete="off"
                disabled={chatSending}
                maxLength={1000}
                onChange={(event) => setChatDraft(event.target.value)}
                placeholder="Escribe tu pregunta..."
                value={chatDraft}
              />
              <button
                aria-label="Enviar mensaje"
                className="client-chat-send"
                disabled={chatSending || !chatDraft.trim()}
                type="submit"
              >
                ➤
              </button>
            </form>
            {chatError && <p className="client-chat-error" role="alert">{chatError}</p>}
          </section>
        )}

        {view === 'appointments' && (
          <section className="client-scroll" aria-labelledby="appointments-title">
            <h2 id="appointments-title">Tu cita</h2>
            {loadingAppointments ? (
              <p className="client-empty" role="status">Cargando tus citas...</p>
            ) : appointments.actual ? (
              <article className="client-card">
                <h3>{formatoFechaHora(appointments.actual.inicio)}</h3>
                <p>Duración: 40 minutos</p>
                <span className="client-pill">Confirmada</span>
                {appointments.actual.cancelable ? (
                  <>
                    <button
                      className="client-button client-danger"
                      onClick={() => setModal({ type: 'cancel', id: appointments.actual.id })}
                      type="button"
                    >
                      Cancelar cita
                    </button>
                    <p className="client-hint">
                      Puedes cancelar hasta {formatoFechaHora(appointments.actual.limiteCancelacion)}.
                    </p>
                  </>
                ) : (
                  <p className="client-hint">Ya no se puede cancelar online. Contacta con la barbería.</p>
                )}
              </article>
            ) : (
              <p className="client-empty">No tienes ninguna cita.</p>
            )}
            {appointments.actual && (
              <p className="client-hint">
                Solo puedes tener una cita futura activa. Cancélala antes de elegir otra fecha.
              </p>
            )}
          </section>
        )}

        {view === 'history' && (
          <section className="client-scroll" aria-labelledby="history-title">
            <h2 id="history-title">Historial de citas</h2>
            {loadingAppointments ? (
              <p className="client-empty" role="status">Cargando el historial...</p>
            ) : appointments.historial.length === 0 ? (
              <p className="client-empty">Aún no tienes citas en el historial.</p>
            ) : appointments.historial.map((appointment) => (
              <article className="client-card" key={appointment.id}>
                <h3>{formatoFechaHora(appointment.inicio)}</h3>
                <p>Duración: 40 minutos</p>
                <span className={`client-pill ${appointment.estado === 'CANCELADA' ? 'is-cancelled' : ''}`}>
                  {appointment.estado === 'CANCELADA' ? 'Cancelada' : 'Completada'}
                </span>
              </article>
            ))}
          </section>
        )}

        {view === 'calendar' && (
          <section className="client-calendar" aria-labelledby="calendar-title">
            <div className="client-month">
              <button
                aria-label="Mes anterior"
                className="client-icon-button"
                disabled={currentMonth}
                onClick={() => changeMonth(-1)}
                type="button"
              >
                ‹
              </button>
              <h2 id="calendar-title">{formatoMes(month)}</h2>
              <button
                aria-label="Mes siguiente"
                className="client-icon-button"
                onClick={() => changeMonth(1)}
                type="button"
              >
                ›
              </button>
            </div>
            <div aria-label="Calendario de disponibilidad" className="client-calendar-grid">
              {['L', 'M', 'X', 'J', 'V', 'S', 'D'].map((day) => (
                <span className="client-weekday" key={day}>{day}</span>
              ))}
              {Array.from({ length: firstWeekday }, (_, index) => (
                <span aria-hidden="true" key={`empty-${index}`} />
              ))}
              {days.map((day) => {
                const date = `${month}-${String(day).padStart(2, '0')}`
                const available = availableDates.has(date)
                return (
                  <button
                    aria-label={`${day}${available ? ', con huecos disponibles' : ', sin huecos disponibles'}`}
                    aria-pressed={selectedDate === date}
                    className={[
                      'client-day',
                      available ? 'is-available' : '',
                      date === today ? 'is-today' : '',
                      selectedDate === date ? 'is-selected' : '',
                    ].filter(Boolean).join(' ')}
                    disabled={!available || loadingCalendar || loadingAppointments || Boolean(appointments.actual)}
                    key={date}
                    onClick={() => {
                      setSlots([])
                      setLoadingSlots(true)
                      setSelectedDate(date)
                    }}
                    type="button"
                  >
                    {day}
                  </button>
                )
              })}
            </div>
            {!appointments.actual && (
              <p className="client-hint">
                Selecciona una fecha disponible; debajo del calendario aparecerán los horarios que puedes reservar.
              </p>
            )}
            {appointments.actual && (
              <article aria-live="polite" className="client-confirmed-notice">
                <h3>Cita confirmada: {formatoCitaConfirmada(appointments.actual.inicio)}</h3>
                <p>Ya tienes una cita activa. Para reservar otra, cancélala desde «Mis citas» o espera a que finalice.</p>
              </article>
            )}
            {loadingCalendar && <p className="client-empty" role="status">Consultando disponibilidad...</p>}
            {!loadingCalendar && selectedDate && !appointments.actual && (
              <div className="client-slots">
                <h3>{FORMATO_DIA.format(fechaAlMediodiaUtc(selectedDate))}</h3>
                {loadingAppointments ? (
                  <p className="client-empty" role="status">Comprobando tus citas...</p>
                ) : loadingSlots ? (
                  <p className="client-empty" role="status">Consultando horas...</p>
                ) : slots.length ? (
                  <div className="client-slot-grid">
                    {slots.map((time) => (
                      <button
                        className="client-slot"
                        key={time}
                        onClick={() => setModal({ type: 'reserve', time: time.slice(0, 5) })}
                        type="button"
                      >
                        {time.slice(0, 5)}
                      </button>
                    ))}
                  </div>
                ) : (
                  <p className="client-empty">No quedan huecos libres para este día.</p>
                )}
              </div>
            )}
            {!loadingCalendar && !selectedDate && !appointments.actual && (
              <p className="client-empty">Elige un día verde para consultar sus horas disponibles.</p>
            )}
          </section>
        )}
      </main>

      {modal && (
        <div className="client-overlay" onClick={() => setModal(null)} role="presentation">
          <section
            aria-labelledby="confirm-title"
            aria-modal="true"
            className="client-dialog"
            onClick={(event) => event.stopPropagation()}
            role="dialog"
          >
            <h2 id="confirm-title">
              {modal.type === 'reserve' ? '¿Confirmar la reserva?' : '¿Cancelar esta cita?'}
            </h2>
            <p>
              {modal.type === 'reserve'
                ? `${FORMATO_DIA.format(fechaAlMediodiaUtc(selectedDate))} a las ${modal.time} (40 min).`
                : 'La cita pasará al historial como cancelada; no se borrará de la base de datos.'}
            </p>
            <div className="client-dialog-actions">
              <button className="client-button" disabled={submitting} onClick={() => setModal(null)} type="button">
                Volver
              </button>
              <button className="client-primary" disabled={submitting} onClick={confirmAction} type="button">
                {submitting ? 'Guardando...' : 'Confirmar'}
              </button>
            </div>
          </section>
        </div>
      )}

      {toast && <div className="client-toast" role="status">{toast}</div>}
    </div>
  )
}

export default ClientApp

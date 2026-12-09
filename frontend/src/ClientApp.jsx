import { useCallback, useEffect, useMemo, useState } from 'react'
import {
  cancelarCita,
  consultarDiasDisponibles,
  consultarHuecosDisponibles,
  consultarMisCitas,
  reservarCita,
} from './services/citas'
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

function formatoCitaConfirmada(value) {
  return `${FORMATO_DIA_CITA.format(new Date(value))} · ${FORMATO_HORA.format(new Date(value))}`
}

function fechaAlMediodiaUtc(fecha) {
  return new Date(`${fecha}T12:00:00Z`)
}

function iniciales(profile) {
  return `${profile?.nombre?.[0] || ''}${profile?.apellidos?.[0] || ''}`.toUpperCase() || 'C'
}

function ClientApp({ profile, onLogout, authError, onThemeChange }) {
  const [view, setView] = useState('chat')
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

  function changeMonth(offset) {
    const next = new Date(year, monthNumber - 1 + offset, 1)
    setMonth(`${next.getFullYear()}-${String(next.getMonth() + 1).padStart(2, '0')}`)
    setSelectedDate('')
    setSlots([])
    setLoadingCalendar(true)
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
          aria-label={view === 'calendar' ? 'Volver al chat' : 'Ir al chat'}
          className="client-icon-button"
          onClick={() => showView('chat')}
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
            {view === 'history' ? 'Cita actual' : 'Historial'}
          </button>
        )}
      </div>

      {displayError && <p className="client-error" role="alert">{displayError}</p>}

      <main className="client-content">
        {view === 'chat' && (
          <section aria-labelledby="maintenance-title" className="client-maintenance">
            <div aria-hidden="true" className="client-scissors">✂</div>
            <h2 id="maintenance-title">Chat IA: En desarrollo/mantenimiento</h2>
            <p>El chat está en desarrollo. Mientras tanto, puedes consultar tus citas o reservar desde el calendario.</p>
            <button className="client-primary" onClick={() => showView('calendar')} type="button">
              Agendar cita
            </button>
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
              <p className="client-empty">No tienes ninguna cita futura confirmada.</p>
            )}
            {appointments.actual ? (
              <p className="client-hint">Para reservar otra cita, primero cancela la que tienes activa.</p>
            ) : (
              <button className="client-primary" onClick={() => showView('calendar')} type="button">
                Agendar cita
              </button>
            )}
            <button className="client-button" onClick={() => showView('history')} type="button">
              Ver historial ({appointments.historial.length})
            </button>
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
            <p className="client-hint">
              Días en verde = Días disponibles
            </p>
            {appointments.actual && (
              <article aria-live="polite" className="client-confirmed-notice">
                <h3>Cita confirmada: {formatoCitaConfirmada(appointments.actual.inicio)}</h3>
                <p>Para pedir otra cita, cancela la que tienes o espera a que pase.</p>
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
            {!loadingCalendar && !selectedDate && (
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

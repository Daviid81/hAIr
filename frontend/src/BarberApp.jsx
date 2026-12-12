import { useEffect, useRef, useState } from 'react'
import './BarberApp.css'

// Datos de ejemplo: sustituir por llamadas a services/ cuando existan los endpoints del peluquero.
const ZONA = 'Europe/Madrid'
const TRAMOS = [600, 640, 680, 720, 760, 930, 970, 1010, 1050, 1090, 1130]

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

function claveFecha(fecha) {
  return `${fecha.getFullYear()}-${String(fecha.getMonth() + 1).padStart(2, '0')}-${String(fecha.getDate()).padStart(2, '0')}`
}

function claveDesdeIso(fecha) {
  const [year, month, day] = fecha.split('-').map(Number)
  return claveFecha(new Date(year, month - 1, day))
}

function fechaDesdeIso(fecha) {
  const [year, month, day] = fecha.split('-').map(Number)
  return new Date(year, month - 1, day)
}

function diaMediodia(fecha) {
  const [year, month, day] = fecha.split('-').map(Number)
  return new Date(year, month - 1, day)
}

function sumarDias(fecha, dias) {
  const siguiente = new Date(fecha)
  siguiente.setDate(siguiente.getDate() + dias)
  siguiente.setHours(0, 0, 0, 0)
  return siguiente
}

function inicioMes(fecha) {
  return new Date(fecha.getFullYear(), fecha.getMonth(), 1)
}

function formatoHora(total) {
  return `${String(Math.floor(total / 60)).padStart(2, '0')}:${String(total % 60).padStart(2, '0')}`
}

function formatoDia(fecha) {
  const texto = fecha.toLocaleDateString('es-ES', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
  })
  return texto.charAt(0).toUpperCase() + texto.slice(1)
}

function formatoMes(fecha) {
  const texto = fecha.toLocaleDateString('es-ES', { month: 'long', year: 'numeric' })
  return texto.charAt(0).toUpperCase() + texto.slice(1)
}

function citaFecha(fecha, tramo) {
  const resultado = new Date(fecha)
  resultado.setHours(Math.floor(tramo / 60), tramo % 60, 0, 0)
  return resultado
}

function iniciales(profile) {
  return `${profile?.nombre?.[0] || ''}${profile?.apellidos?.[0] || ''}`.toUpperCase() || 'P'
}

function BarberApp({ profile, onLogout, authError, onThemeChange }) {
  const [hoyIso] = useState(fechaMadrid)
  const [hoy] = useState(() => diaMediodia(hoyIso))
  const [ahora] = useState(() => new Date())
  const manana = sumarDias(hoy, 1)
  const sabado = (() => {
    const fecha = new Date(hoy)
    while (fecha.getDay() !== 6) fecha.setDate(fecha.getDate() + 1)
    return claveFecha(fecha)
  })()
  const diaBloqueado = claveFecha(sumarDias(hoy, 10))

  const clientesIniciales = [
    { id: 1, nombre: 'Carlos García', telefono: '612 345 670', email: 'carlos@ejemplo.com', activo: true },
    { id: 2, nombre: 'Daniel López', telefono: '612 345 671', email: 'daniel@ejemplo.com', activo: true },
    { id: 3, nombre: 'Alejandro Ruiz', telefono: '612 345 672', email: 'alejandro@ejemplo.com', activo: true },
    { id: 4, nombre: 'Pablo Sánchez', telefono: '612 345 673', email: 'pablo@ejemplo.com', activo: true },
    { id: 5, nombre: 'Javier Moreno', telefono: '612 345 674', email: 'javier@ejemplo.com', activo: true },
    { id: 6, nombre: 'Sergio Díaz', telefono: '612 345 675', email: 'sergio@ejemplo.com', activo: true },
  ]

  const citasIniciales = [
    { id: 1, fecha: citaFecha(hoy, 930), clienteId: 1, estado: 'C' },
    { id: 2, fecha: citaFecha(hoy, 970), clienteId: 2, estado: 'C' },
    { id: 3, fecha: citaFecha(manana, 600), clienteId: 3, estado: 'C' },
    { id: 4, fecha: citaFecha(manana, 640), clienteId: 4, estado: 'C' },
  ]
  const diaCompleto = sumarDias(hoy, 3)
  TRAMOS.forEach((tramo, index) => {
    citasIniciales.push({
      id: 100 + index,
      fecha: citaFecha(diaCompleto, tramo),
      clienteId: (index % clientesIniciales.length) + 1,
      estado: 'C',
    })
  })

  const [clientes, setClientes] = useState(clientesIniciales)
  const [citas, setCitas] = useState(citasIniciales)
  const [diasFinSemanaAbiertos] = useState(() => new Set([sabado]))
  const [diasBloqueados] = useState(() => new Set([diaBloqueado]))
  const [bloqueos, setBloqueos] = useState([
    { id: 1, dia: claveFecha(manana), tramo: 720, motivo: 'Descanso' },
    { id: 2, dia: claveFecha(manana), tramo: 760, motivo: 'Descanso' },
  ])
  const [tab, setTab] = useState('citas')
  const [fechaSeleccionada, setFechaSeleccionada] = useState(hoy)
  const [mesCalendario, setMesCalendario] = useState(() => inicioMes(hoy))
  const [menuAbierto, setMenuAbierto] = useState(false)
  const [busquedaClientes, setBusquedaClientes] = useState('')
  const [desdeBloqueo, setDesdeBloqueo] = useState(TRAMOS[0])
  const [hastaBloqueo, setHastaBloqueo] = useState(TRAMOS[TRAMOS.length - 1])
  const [motivoBloqueo, setMotivoBloqueo] = useState('Descanso')
  const [dialogo, setDialogo] = useState(null)
  const [toast, setToast] = useState({ mensaje: '', tipo: '' })
  const dialogoAbierto = dialogo !== null
  const siguienteId = useRef(1000)
  const menuRef = useRef(null)
  const tabsRef = useRef(null)
  const avatarRef = useRef(null)
  const volverRef = useRef(null)
  const confirmarRef = useRef(null)
  const toastTimer = useRef(null)

  const displayError = authError

  useEffect(() => {
    if (!menuAbierto || !menuRef.current || !tabsRef.current) return
    tabsRef.current.style.marginTop = `${menuRef.current.offsetHeight}px`
  }, [menuAbierto])

  useEffect(() => {
    if (!menuAbierto) {
      if (tabsRef.current) tabsRef.current.style.marginTop = '0px'
      return
    }
    function fuera(event) {
      if (!menuRef.current?.contains(event.target) && !avatarRef.current?.contains(event.target)) {
        setMenuAbierto(false)
      }
    }
    function tecla(event) {
      if (event.key === 'Escape') setMenuAbierto(false)
    }
    document.addEventListener('mousedown', fuera)
    document.addEventListener('keydown', tecla)
    return () => {
      document.removeEventListener('mousedown', fuera)
      document.removeEventListener('keydown', tecla)
    }
  }, [menuAbierto])

  useEffect(() => {
    if (!dialogoAbierto) return undefined
    const elemento = volverRef.current
    elemento?.focus()
    function tecla(event) {
      if (event.key === 'Escape') setDialogo(null)
    }
    document.addEventListener('keydown', tecla)
    return () => document.removeEventListener('keydown', tecla)
  }, [dialogoAbierto])

  useEffect(() => () => window.clearTimeout(toastTimer.current), [])

  function mostrarToast(mensaje, tipo = '') {
    window.clearTimeout(toastTimer.current)
    setToast({ mensaje, tipo })
    toastTimer.current = window.setTimeout(() => setToast({ mensaje: '', tipo: '' }), 2800)
  }

  function cambiarTab(nextTab) {
    setTab(nextTab)
    setMenuAbierto(false)
  }

  function cerrarDialogo() {
    setDialogo(null)
  }

  function confirmarDialogo() {
    if (!dialogo) return
    dialogo.onConfirm?.()
  }

  function clientePorId(id) {
    return clientes.find((cliente) => cliente.id === id)
  }

  function citaEn(fecha, tramo) {
    const objetivo = citaFecha(fecha, tramo).getTime()
    return citas.find((cita) => cita.estado === 'C' && cita.fecha.getTime() === objetivo)
  }

  function bloqueoEn(fecha, tramo) {
    const dia = claveFecha(fecha)
    return bloqueos.find((bloqueo) => bloqueo.dia === dia && bloqueo.tramo === tramo)
  }

  function motivoDiaCerrado(fecha) {
    const clave = claveFecha(fecha)
    const finSemana = fecha.getDay() === 0 || fecha.getDay() === 6
    if (diasBloqueados.has(clave)) return 'Día bloqueado desde la plantilla del mes.'
    if (finSemana && !diasFinSemanaAbiertos.has(clave)) {
      return 'Fin de semana cerrado. Para abrirlo, quita la X en la plantilla del mes.'
    }
    return null
  }

  function bloquearTramos(tramos, motivo) {
    const afectadas = tramos
      .map((tramo) => citaEn(fechaSeleccionada, tramo))
      .filter(Boolean)
    const aplicar = () => {
      if (afectadas.length) {
        setCitas((actuales) => actuales.map((cita) => (
          afectadas.some((afectada) => afectada.id === cita.id)
            ? { ...cita, estado: 'X' }
            : cita
        )))
      }
      setBloqueos((actuales) => {
        const siguientes = [...actuales]
        tramos.forEach((tramo) => {
          if (!bloqueoEn(fechaSeleccionada, tramo)) {
            siguienteId.current += 1
            siguientes.push({
              id: siguienteId.current,
              dia: claveFecha(fechaSeleccionada),
              tramo,
              motivo,
            })
          }
        })
        return siguientes
      })
      mostrarToast(afectadas.length
        ? `${afectadas.length} cita(s) cancelada(s). Correo enviado a los clientes`
        : 'Tramo bloqueado')
    }

    if (!afectadas.length) {
      aplicar()
      return
    }
    const detalle = afectadas.map((cita) => {
      const cliente = clientePorId(cita.clienteId)
      return `${cliente?.nombre || 'Cliente'} (${formatoHora(cita.fecha.getHours() * 60 + cita.fecha.getMinutes())})`
    }).join(', ')
    setDialogo({
      title: 'Hay citas en este tramo',
      text: `Se cancelarán: ${detalle}. Cada cliente recibirá un correo para contactar con el peluquero o reservar otro día.`,
      confirmText: 'Cancelar citas y bloquear',
      confirmStyle: 'd',
      onConfirm: () => {
        aplicar()
        setDialogo(null)
      },
    })
  }

  function crearCita(tramo) {
    let seleccionado = null
    const buscarInicial = ''
    const estadoInicial = { busqueda: buscarInicial, seleccionado }

    function DialogoCrearCita() {
      const [busqueda, setBusqueda] = useState(estadoInicial.busqueda)
      const [clienteSeleccionado, setClienteSeleccionado] = useState(estadoInicial.seleccionado)

      const clientesEncontrados = clientes.filter((cliente) => {
        if (!cliente.activo) return false
        const termino = busqueda.trim().toLowerCase()
        if (!termino) return true
        const telefono = cliente.telefono.replace(/\s/g, '')
        const terminoTelefono = termino.replace(/\s/g, '')
        return cliente.nombre.toLowerCase().includes(termino)
          || cliente.email.toLowerCase().includes(termino)
          || telefono.includes(terminoTelefono)
      }).slice(0, 6)

      function elegirCliente(cliente) {
        seleccionado = cliente.id
        setClienteSeleccionado(cliente.id)
        setDialogo((actual) => actual ? { ...actual, confirmDisabled: false } : actual)
      }

      return (
        <>
          <input
            aria-label="Buscar cliente"
            className="barber-input barber-create-search"
            onChange={(event) => setBusqueda(event.target.value)}
            placeholder="Nombre, teléfono o correo…"
            type="search"
            value={busqueda}
          />
          <div className="barber-client-results">
            {clientesEncontrados.map((cliente) => (
              <button
                className={`barber-client-result ${clienteSeleccionado === cliente.id ? 'is-selected' : ''}`}
                key={cliente.id}
                onClick={() => elegirCliente(cliente)}
                type="button"
              >
                <strong>{cliente.nombre}</strong>
                <small>{cliente.telefono} · {cliente.email}</small>
              </button>
            ))}
            {!clientesEncontrados.length && <p>Ningún cliente coincide.</p>}
          </div>
        </>
      )
    }

    setDialogo({
      title: 'Crear cita',
      text: `${formatoDia(fechaSeleccionada)} a las ${formatoHora(tramo)} (40 min)`,
      confirmText: 'Crear cita',
      confirmStyle: 'p',
      extra: <DialogoCrearCita />,
      confirmDisabled: true,
      onConfirm: () => {
        if (!seleccionado) return
        siguienteId.current += 1
        setCitas((actuales) => [
          ...actuales,
          { id: siguienteId.current, fecha: citaFecha(fechaSeleccionada, tramo), clienteId: seleccionado, estado: 'C' },
        ])
        setDialogo(null)
        mostrarToast('Cita creada. Correo enviado al cliente')
      },
    })
  }

  function cancelarCita(cita) {
    setDialogo({
      title: '¿Cancelar la cita?',
      text: `${clientePorId(cita.clienteId)?.nombre} · ${formatoHora(cita.fecha.getHours() * 60 + cita.fecha.getMinutes())}. El hueco quedará libre.`,
      confirmText: 'Sí, cancelar',
      confirmStyle: 'd',
      onConfirm: () => {
        setCitas((actuales) => actuales.map((actual) => (
          actual.id === cita.id ? { ...actual, estado: 'X' } : actual
        )))
        setDialogo(null)
        mostrarToast('Cita cancelada')
      },
    })
  }

  function desactivarCliente(cliente) {
    if (!cliente.activo) {
      setClientes((actuales) => actuales.map((actual) => (
        actual.id === cliente.id ? { ...actual, activo: true } : actual
      )))
      mostrarToast('Cliente activado')
      return
    }

    function cambiarFechaDesdeInput(valor) {
      if (valor) setFechaSeleccionada(diaMediodia(valor))
    }
    setDialogo({
      title: '¿Desactivar cliente?',
      text: `${cliente.nombre} no podrá iniciar sesión ni reservar. Sus citas se conservan.`,
      confirmText: 'Desactivar',
      confirmStyle: 'd',
      onConfirm: () => {
        setClientes((actuales) => actuales.map((actual) => (
          actual.id === cliente.id ? { ...actual, activo: false } : actual
        )))
        setDialogo(null)
        mostrarToast('Cliente desactivado')
      },
    })
  }

  function depurarCitas() {
    const corte = new Date(hoy)
    corte.setMonth(corte.getMonth() - 3)
    const fechaCorte = corte.toLocaleDateString('es-ES', { day: 'numeric', month: 'long', year: 'numeric' })
    setDialogo({
      title: 'Depurar citas antiguas',
      text: `Vas a borrar las citas anteriores al ${fechaCorte} y conservar solo las de los últimos 3 meses. Hay 57 citas afectadas. ¿Quieres continuar?`,
      confirmText: 'Continuar',
      confirmStyle: 'p',
      onConfirm: () => setDialogo({
        title: 'Esta acción es definitiva',
        text: 'No se puede deshacer. ¿Seguro que quieres borrar definitivamente 57 citas?',
        confirmText: 'Sí, borrar definitivamente',
        confirmStyle: 'd',
        onConfirm: () => {
          setDialogo(null)
          mostrarToast('Se han borrado 57 citas')
        },
      }),
    })
  }

  function vistaCitas() {
    const clave = claveFecha(fechaSeleccionada)
    const motivo = motivoDiaCerrado(fechaSeleccionada)
    const purga = (
      <div className="barber-card barber-purge">
        <h3>Depurar citas antiguas</h3>
        <p>Borra definitivamente las citas anteriores a los últimos 3 meses.</p>
        <button className="barber-button barber-danger" onClick={depurarCitas} type="button">
          Depurar citas antiguas
        </button>
      </div>
    )

    function bloquearVarios() {
      const inicio = TRAMOS.indexOf(Number(desdeBloqueo))
      const fin = TRAMOS.indexOf(Number(hastaBloqueo))
      if (fin < inicio) {
        mostrarToast('La hora final debe ser posterior a la inicial', 'bad')
        return
      }
      bloquearTramos(TRAMOS.slice(inicio, fin + 1), motivoBloqueo.trim() || 'Descanso')
    }

    if (motivo) {
      return (
        <>
          <div className="barber-day-nav">
            <button
              aria-label="Día anterior"
              className="barber-icon-button"
              onClick={() => setFechaSeleccionada((fecha) => sumarDias(fecha, -1))}
              type="button"
            >
              ‹
            </button>
            <div className="barber-day-title"><strong>{formatoDia(fechaSeleccionada)}</strong></div>
            <button
              aria-label="Día siguiente"
              className="barber-icon-button"
              onClick={() => setFechaSeleccionada((fecha) => sumarDias(fecha, 1))}
              type="button"
            >
              ›
            </button>
          </div>
          <div className="barber-actions barber-date-actions">
            <button
              className="barber-button barber-today"
              onClick={() => setFechaSeleccionada(hoy)}
              type="button"
            >
              Hoy
            </button>
            <input
              aria-label="Elegir fecha"
              className="barber-input"
              onChange={(event) => cambiarFechaDesdeInput(event.target.value)}
              type="date"
              value={clave}
            />
          </div>
          <div className="barber-empty">{motivo}</div>
          <div className="barber-actions">
            <button className="barber-button" onClick={() => cambiarTab('calendario')} type="button">
              Ir al Calendario
            </button>
          </div>
          {purga}
        </>
      )
    }

    let citasDia = 0
    let bloqueadosDia = 0
    const filas = TRAMOS.map((tramo) => {
      const fechaTramo = citaFecha(fechaSeleccionada, tramo)
      const cita = citaEn(fechaSeleccionada, tramo)
      const bloqueo = bloqueoEn(fechaSeleccionada, tramo)
      const pasado = fechaTramo < ahora
      let clase = ''
      let informacion = ''
      let accion = ''

      if (cita) {
        citasDia += 1
        const cliente = clientePorId(cita.clienteId)
        clase = 'is-cita'
        informacion = (
          <>
            <strong>{cliente?.nombre}</strong>
            <small>{cliente?.telefono}</small>
          </>
        )
        accion = pasado ? null : (
          <button
            className="barber-small barber-danger"
            onClick={() => cancelarCita(cita)}
            type="button"
          >
            Cancelar
          </button>
        )
      } else if (bloqueo) {
        bloqueadosDia += 1
        clase = 'is-blocked'
        informacion = (
          <>
            <strong>🔒 {bloqueo.motivo}</strong>
            <small>Tramo bloqueado</small>
          </>
        )
      } else {
        informacion = (
          <span className="barber-free">{pasado ? 'Sin cita' : 'Libre'}</span>
        )
        accion = pasado ? null : (
          <button
            className="barber-small barber-primary"
            onClick={() => crearCita(tramo)}
            type="button"
          >
            + Cita
          </button>
        )
      }

      let candado = null
      if (!pasado) {
        candado = (
          <button
            aria-label={`${bloqueo ? 'Desbloquear' : 'Bloquear'} tramo ${formatoHora(tramo)}`}
            className="barber-small"
            onClick={() => {
              if (bloqueo) {
                setBloqueos((actuales) => actuales.filter((actual) => actual.id !== bloqueo.id))
                mostrarToast('Tramo desbloqueado')
              } else {
                bloquearTramos([tramo], 'Bloqueado')
              }
            }}
            type="button"
          >
            {bloqueo ? '🔓' : '🔒'}
          </button>
        )
      }

      return (
        <div className={`barber-row ${clase} ${pasado ? 'past' : ''}`} key={tramo}>
          <span className="barber-time">{formatoHora(tramo)}</span>
          <div className="barber-info">{informacion}</div>
          {accion || <span />}
          {candado || <span />}
        </div>
      )
    })

    return (
      <>
        <div className="barber-day-nav">
          <button
            aria-label="Día anterior"
            className="barber-icon-button"
            onClick={() => setFechaSeleccionada((fecha) => sumarDias(fecha, -1))}
            type="button"
          >
            ‹
          </button>
          <div className="barber-day-title"><strong>{formatoDia(fechaSeleccionada)}</strong></div>
          <button
            aria-label="Día siguiente"
            className="barber-icon-button"
            onClick={() => setFechaSeleccionada((fecha) => sumarDias(fecha, 1))}
            type="button"
          >
            ›
          </button>
        </div>
        <div className="barber-actions barber-date-actions">
          <button
            className="barber-button barber-today"
            onClick={() => setFechaSeleccionada(hoy)}
            type="button"
          >
            Hoy
          </button>
          <input
            aria-label="Elegir fecha"
            className="barber-input"
            onChange={(event) => cambiarFechaDesdeInput(event.target.value)}
            type="date"
            value={clave}
          />
        </div>
        <div className="barber-summary">
          <span><strong>{citasDia}</strong> citas</span>
          <span><strong>{bloqueadosDia}</strong> bloqueados</span>
          <span><strong>{TRAMOS.length - citasDia - bloqueadosDia}</strong> libres</span>
        </div>
        <details className="barber-card barber-multi-block">
          <summary>Bloquear varios tramos</summary>
          <div className="barber-fields">
            <div>
              <label htmlFor="barber-desde">Desde</label>
              <select
                className="barber-input"
                id="barber-desde"
                onChange={(event) => setDesdeBloqueo(Number(event.target.value))}
                value={desdeBloqueo}
              >
                {TRAMOS.map((tramo) => (
                  <option key={tramo} value={tramo}>{formatoHora(tramo)}</option>
                ))}
              </select>
            </div>
            <div>
              <label htmlFor="barber-hasta">Hasta</label>
              <select
                className="barber-input"
                id="barber-hasta"
                onChange={(event) => setHastaBloqueo(Number(event.target.value))}
                value={hastaBloqueo}
              >
                {TRAMOS.map((tramo) => (
                  <option key={tramo} value={tramo}>{formatoHora(tramo + 40)}</option>
                ))}
              </select>
            </div>
          </div>
          <div className="barber-multi-motive">
            <label htmlFor="barber-motivo">Motivo</label>
            <input
              className="barber-input"
              id="barber-motivo"
              onChange={(event) => setMotivoBloqueo(event.target.value)}
              type="text"
              value={motivoBloqueo}
            />
          </div>
          <button
            className="barber-button barber-primary barber-full"
            onClick={bloquearVarios}
            type="button"
          >
            Bloquear tramos
          </button>
          <p>Si hay citas en esos tramos se cancelan y se avisa a los clientes por correo.</p>
        </details>
        {filas}
        {purga}
      </>
    )
  }

  function informacionDia(fecha) {
    const clave = claveFecha(fecha)
    const finSemana = fecha.getDay() === 0 || fecha.getDay() === 6
    if (diasBloqueados.has(clave)) return { clase: 'blocked', marca: 'X' }
    if (finSemana && !diasFinSemanaAbiertos.has(clave)) return { clase: 'weekend', marca: 'X' }
    if (fecha < hoy) return { clase: '', marca: '' }
    let libres = 0
    let bloqueados = 0
    TRAMOS.forEach((tramo) => {
      if (bloqueoEn(fecha, tramo)) bloqueados += 1
      else if (!citaEn(fecha, tramo) && citaFecha(fecha, tramo) > ahora) libres += 1
    })
    if (!libres) return { clase: 'full', marca: '' }
    return { clase: bloqueados ? 'busy' : 'available', marca: '' }
  }

  function vistaCalendario() {
    const year = mesCalendario.getFullYear()
    const month = mesCalendario.getMonth()
    const diasMes = new Date(year, month + 1, 0).getDate()
    const offset = (new Date(year, month, 1).getDay() + 6) % 7
    const hoyClave = claveFecha(hoy)
    const celdas = []
    for (let index = 0; index < offset; index += 1) celdas.push(<span key={`empty-${index}`} />)
    for (let dia = 1; dia <= diasMes; dia += 1) {
      const fecha = new Date(year, month, dia)
      const clave = claveFecha(fecha)
      const info = informacionDia(fecha)
      celdas.push(
        <button
          aria-label={`${dia}`}
          className={`barber-day ${info.clase} ${clave === hoyClave ? 'today' : ''}`}
          key={clave}
          onClick={() => {
            setFechaSeleccionada(fecha)
            cambiarTab('citas')
          }}
          type="button"
        >
          <span>{dia}</span>
          <i>{info.marca}</i>
        </button>,
      )
    }

    return (
      <>
        <div className="barber-calendar-nav">
          <button
            aria-label="Mes anterior"
            className="barber-icon-button"
            onClick={() => setMesCalendario((fecha) => new Date(fecha.getFullYear(), fecha.getMonth() - 1, 1))}
            type="button"
          >
            ‹
          </button>
          <strong>{formatoMes(mesCalendario)}</strong>
          <button
            aria-label="Mes siguiente"
            className="barber-icon-button"
            onClick={() => setMesCalendario((fecha) => new Date(fecha.getFullYear(), fecha.getMonth() + 1, 1))}
            type="button"
          >
            ›
          </button>
        </div>
        <div className="barber-calendar">
          {['L', 'M', 'X', 'J', 'V', 'S', 'D'].map((dia) => (
            <span className="barber-day-name" key={dia}>{dia}</span>
          ))}
          {celdas}
        </div>
        <div className="barber-legend">
          <span><i className="barber-square available" /> Citas disponibles</span>
          <span><i className="barber-square busy" /> Con un tramo horario bloqueado</span>
          <span><i className="barber-square blocked">X</i> Día bloqueado</span>
          <span><i className="barber-square closed" /> Día completo (con X gris: fin de semana cerrado)</span>
          <span><i className="barber-square today" /> Hoy</span>
        </div>
        <div className="barber-card barber-template">
          <h3>Plantilla del mes</h3>
          <p>Descárgala, marca con X los días cerrados y súbela. Los sábados y domingos vienen con X; quítala para abrirlos. Aquí solo se bloquean días enteros. Los tramos horarios se gestionan en Citas.</p>
          <div className="barber-actions barber-template-actions">
            {/* Pendiente de implementar */}
            <button className="barber-button" type="button">Descargar .xlsx</button>
            {/* Pendiente de implementar */}
            <button className="barber-button barber-primary" type="button">Subir plantilla</button>
          </div>
        </div>
      </>
    )
  }

  function vistaClientes() {
    const termino = busquedaClientes.trim().toLowerCase()
    const coincidentes = clientes.filter((cliente) => (
      `${cliente.nombre}${cliente.email}`.toLowerCase().includes(termino)
    ))

    return (
      <>
        <div className="barber-actions">
          <input
            aria-label="Buscar cliente"
            className="barber-input"
            onChange={(event) => setBusquedaClientes(event.target.value)}
            placeholder="Buscar cliente…"
            type="search"
            value={busquedaClientes}
          />
        </div>
        {coincidentes.map((cliente) => (
          <div className="barber-row barber-client-row" key={cliente.id}>
            <div className="barber-info">
              <strong>{cliente.nombre}{cliente.activo ? '' : ' (desactivado)'}</strong>
              <small>{cliente.telefono} · {cliente.email}</small>
            </div>
            <button
              className={`barber-small ${cliente.activo ? 'barber-danger' : ''}`}
              onClick={() => desactivarCliente(cliente)}
              type="button"
            >
              {cliente.activo ? 'Desactivar' : 'Activar'}
            </button>
          </div>
        ))}
        {!coincidentes.length && <div className="barber-empty">Ningún cliente coincide.</div>}
      </>
    )
  }

  return (
    <div className="barber">
      <header className="barber-header">
        <span />
        <h1>✂ Panel del peluquero</h1>
        <button
          aria-controls="barber-profile-menu"
          aria-expanded={menuAbierto}
          aria-haspopup="true"
          aria-label="Abrir menú de perfil"
          className="barber-icon-button barber-avatar"
          onClick={() => setMenuAbierto((abierto) => !abierto)}
          ref={avatarRef}
          type="button"
        >
          {iniciales(profile)}
        </button>
        {menuAbierto && (
          <div className="barber-profile-menu" id="barber-profile-menu" ref={menuRef} role="menu">
            <p><strong>{profile?.nombre} {profile?.apellidos}</strong></p>
            <p className="barber-profile-email">{profile?.email}</p>
            <button
              className="barber-profile-row"
              onClick={onThemeChange}
              role="menuitem"
              type="button"
            >
              <span>Cambiar tema</span><span aria-hidden="true">◐</span>
            </button>
            <button
              className="barber-profile-row"
              onClick={onLogout}
              role="menuitem"
              type="button"
            >
              <span>Cerrar sesión</span><span aria-hidden="true">⎋</span>
            </button>
          </div>
        )}
      </header>
      {displayError && <p className="barber-auth-error" role="alert">{displayError}</p>}
      <nav className="barber-tabs" ref={tabsRef} role="tablist">
        <button
          aria-selected={tab === 'citas'}
          className="barber-tab"
          onClick={() => cambiarTab('citas')}
          role="tab"
          type="button"
        >
          Citas
        </button>
        <button
          aria-selected={tab === 'calendario'}
          className="barber-tab"
          onClick={() => cambiarTab('calendario')}
          role="tab"
          type="button"
        >
          Calendario
        </button>
        <button
          aria-selected={tab === 'clientes'}
          className="barber-tab"
          onClick={() => cambiarTab('clientes')}
          role="tab"
          type="button"
        >
          Clientes
        </button>
      </nav>
      <main className="barber-content">
        {tab === 'citas' && vistaCitas()}
        {tab === 'calendario' && vistaCalendario()}
        {tab === 'clientes' && vistaClientes()}
      </main>
      {dialogo && (
        <div
          className="barber-overlay"
          onMouseDown={(event) => {
            if (event.target === event.currentTarget) cerrarDialogo()
          }}
        >
          <div aria-labelledby="barber-dialog-title" aria-modal="true" className="barber-dialog" role="dialog">
            <h2 id="barber-dialog-title">{dialogo.title}</h2>
            <p>{dialogo.text}</p>
            {dialogo.extra}
            <div className="barber-actions barber-dialog-actions">
              <button
                className="barber-button"
                onClick={cerrarDialogo}
                ref={volverRef}
                type="button"
              >
                Volver
              </button>
              <button
                className={`barber-button ${dialogo.confirmStyle === 'd' ? 'barber-danger' : 'barber-primary'}`}
                disabled={dialogo.confirmDisabled}
                onClick={confirmarDialogo}
                ref={confirmarRef}
                type="button"
              >
                {dialogo.confirmText}
              </button>
            </div>
          </div>
        </div>
      )}
      {toast.mensaje && (
        <div className={`barber-toast ${toast.tipo === 'bad' ? 'bad' : ''}`} role="status">
          {toast.mensaje}
        </div>
      )}
    </div>
  )
}

export default BarberApp

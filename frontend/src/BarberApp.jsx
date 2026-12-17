import { useEffect, useRef, useState } from 'react'
import { strToU8, zipSync } from 'fflate'
import {
  bloquearHorarioAdmin,
  cancelarCitaAdmin,
  consultarBloqueosAdmin,
  consultarCitasAdmin,
  consultarCitasClienteAdmin,
  consultarEstadisticasAdmin,
  consultarUsuariosAdmin,
  crearCitaAdmin,
  desactivarUsuarioAdmin,
  eliminarUsuarioAdmin,
  importarPlantillaAdmin,
  desbloquearDiaAdmin,
  desbloquearHorarioAdmin,
  reactivarUsuarioAdmin,
} from './services/admin'
import { consultarDiasDisponibles, consultarHuecosDisponibles } from './services/citas'
import './BarberApp.css'

const ZONA = 'Europe/Madrid'
const TRAMOS = [600, 640, 680, 720, 760, 930, 970, 1010, 1050, 1090, 1130]
const CLIENTES_POR_PAGINA = 10

function escaparXml(value) {
  return String(value)
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&apos;')
}

function celdaXlsx(referencia, valor, estilo = 0) {
  return `<c r="${referencia}" s="${estilo}" t="inlineStr"><is><t xml:space="preserve">${escaparXml(valor)}</t></is></c>`
}

function crearPlantillaXlsx(year, month, monthName) {
  const dayCount = new Date(year, month + 1, 0).getDate()
  const filas = [
    `<row r="1" ht="28" customHeight="1">${celdaXlsx('A1', `Plantilla de cierres · ${monthName}`, 1)}</row>`,
    `<row r="2" ht="36" customHeight="1">${celdaXlsx('A2', 'Marca X para cerrar el día completo. Los sábados y domingos vienen marcados; borra la X para abrirlos.', 3)}</row>`,
    `<row r="4">${celdaXlsx('A4', 'Fecha', 2)}${celdaXlsx('B4', 'Día', 2)}${celdaXlsx('C4', 'Bloquear día completo (X)', 2)}</row>`,
  ]

  for (let day = 1; day <= dayCount; day += 1) {
    const date = new Date(year, month, day)
    const dateString = `${year}-${String(month + 1).padStart(2, '0')}-${String(day).padStart(2, '0')}`
    const weekday = date.toLocaleDateString('es-ES', { weekday: 'long' })
    const weekend = date.getDay() === 0 || date.getDay() === 6
    const row = day + 4
    filas.push(
      `<row r="${row}">${celdaXlsx(`A${row}`, dateString)}${celdaXlsx(`B${row}`, weekday)}${celdaXlsx(`C${row}`, weekend ? 'X' : '')}</row>`,
    )
  }

  const xml = (body) => `<?xml version="1.0" encoding="UTF-8" standalone="yes"?>${body}`
  const files = {
    '[Content_Types].xml': strToU8(xml(`
      <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
        <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
        <Default Extension="xml" ContentType="application/xml"/>
        <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
        <Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>
        <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
      </Types>`)),
    '_rels/.rels': strToU8(xml(`
      <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
      </Relationships>`)),
    'xl/workbook.xml': strToU8(xml(`
      <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
        <sheets><sheet name="Cierres" sheetId="1" r:id="rId1"/></sheets>
      </workbook>`)),
    'xl/_rels/workbook.xml.rels': strToU8(xml(`
      <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
        <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/>
        <Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
      </Relationships>`)),
    'xl/styles.xml': strToU8(xml(`
      <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
        <fonts count="3">
          <font><sz val="11"/><name val="Calibri"/><color rgb="FF292524"/></font>
          <font><b/><sz val="16"/><name val="Calibri"/><color rgb="FFFFFFFF"/></font>
          <font><b/><sz val="11"/><name val="Calibri"/><color rgb="FF292524"/></font>
        </fonts>
        <fills count="4">
          <fill><patternFill patternType="none"/></fill>
          <fill><patternFill patternType="gray125"/></fill>
          <fill><patternFill patternType="solid"><fgColor rgb="FF713F12"/><bgColor indexed="64"/></patternFill></fill>
          <fill><patternFill patternType="solid"><fgColor rgb="FFFDE68A"/><bgColor indexed="64"/></patternFill></fill>
        </fills>
        <borders count="2">
          <border><left/><right/><top/><bottom/><diagonal/></border>
          <border><left/><right/><top/><bottom style="thin"><color rgb="FFD8CBBB"/></bottom><diagonal/></border>
        </borders>
        <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>
        <cellXfs count="4">
          <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>
          <xf numFmtId="0" fontId="1" fillId="2" borderId="0" xfId="0" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="center"/></xf>
          <xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/>
          <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment wrapText="1" vertical="center"/></xf>
        </cellXfs>
        <cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>
      </styleSheet>`)),
    'xl/worksheets/sheet1.xml': strToU8(xml(`
      <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
        <dimension ref="A1:C${dayCount + 4}"/>
        <sheetViews><sheetView workbookViewId="0"><pane ySplit="4" topLeftCell="A5" activePane="bottomLeft" state="frozen"/><selection pane="bottomLeft" activeCell="A5" sqref="A5"/></sheetView></sheetViews>
        <cols><col min="1" max="1" width="16" customWidth="1"/><col min="2" max="2" width="20" customWidth="1"/><col min="3" max="3" width="32" customWidth="1"/></cols>
        <sheetData>${filas.join('')}</sheetData>
        <autoFilter ref="A4:C${dayCount + 4}"/>
        <mergeCells count="2"><mergeCell ref="A1:C1"/><mergeCell ref="A2:C2"/></mergeCells>
      </worksheet>`)),
  }
  return zipSync(files, { level: 6 })
}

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

function formatoFechaHoraCita(value) {
  return new Intl.DateTimeFormat('es-ES', {
    timeZone: ZONA,
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(value))
}

function formatoMes(fecha) {
  const texto = fecha.toLocaleDateString('es-ES', { month: 'long', year: 'numeric' })
  return texto.charAt(0).toUpperCase() + texto.slice(1)
}

function etiquetaCrecimientoUsuarios(usuarios) {
  if (!usuarios) return ''

  const usuariosIniciales = usuarios.anteriores
  const usuariosNuevos = usuarios.nuevos
  if (usuariosIniciales === 0) {
    return usuariosNuevos > 0
      ? `No había base previa; se incorporaron ${usuariosNuevos} usuarios`
      : 'Sin usuarios registrados'
  }
  if (usuariosNuevos === 0) return 'Sin crecimiento'

  const porcentaje = (usuariosNuevos / usuariosIniciales) * 100
  const porcentajeTexto = porcentaje.toLocaleString('es-ES', { maximumFractionDigits: 1 })
  return `Crecimiento del ${porcentajeTexto}%`
}

function citaFecha(fecha, tramo) {
  const resultado = new Date(fecha)
  resultado.setHours(Math.floor(tramo / 60), tramo % 60, 0, 0)
  return resultado
}

function iniciales(profile) {
  return `${profile?.nombre?.[0] || ''}${profile?.apellidos?.[0] || ''}`.toUpperCase() || 'P'
}

function fechaDeIso(value) {
  const partes = new Intl.DateTimeFormat('en-CA', {
    timeZone: ZONA,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).formatToParts(new Date(value))
  const parte = (tipo) => partes.find((item) => item.type === tipo)?.value
  return `${parte('year')}-${parte('month')}-${parte('day')}`
}

function minutosDeIso(value) {
  const texto = new Intl.DateTimeFormat('en-GB', {
    timeZone: ZONA,
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).format(new Date(value))
  return minutosDeHora(texto)
}

function minutosDeHora(value) {
  const [hora, minuto] = value.split(':').map(Number)
  return hora * 60 + minuto
}

function textoCitaCancelada(cita) {
  const nombre = [cita.nombre, cita.apellidos].filter(Boolean).join(' ') || 'Cliente'
  const hora = cita.inicio
    ? formatoHora(minutosDeIso(cita.inicio))
    : formatoHora(minutosDeHora(cita.hora))
  const fecha = cita.fecha
    ? `${formatoDia(diaMediodia(cita.fecha))} de ${diaMediodia(cita.fecha).getFullYear()} · `
    : ''
  return `${nombre} · ${fecha}${hora}. El hueco quedará libre y se avisará al cliente por correo.`
}

function textoConfirmacionBloqueo(citas) {
  const nombres = citas.slice(0, 3).map((cita) => {
    const nombre = [cita.nombre, cita.apellidos].filter(Boolean).join(' ') || 'Cliente'
    return `${nombre} · ${formatoHora(minutosDeIso(cita.inicio))}`
  })
  const restantes = citas.length - nombres.length
  const otros = restantes > 0
    ? ` y ${restantes} ${restantes === 1 ? 'cliente más' : 'clientes más'}`
    : ''
  const aviso = citas.length === 1
    ? 'Se cancelará su cita y se le avisará por correo.'
    : 'Se cancelarán sus citas y se les avisará a los clientes por correo.'
  return `${nombres.join(', ')}${otros}. ${aviso}`
}

function BarberApp({ profile, onLogout, authError, onThemeChange }) {
  const [hoyIso] = useState(fechaMadrid)
  const [hoy] = useState(() => diaMediodia(hoyIso))
  const [ahora] = useState(() => new Date())
  const [clientesPagina, setClientesPagina] = useState([])
  const [totalClientes, setTotalClientes] = useState(0)
  const [totalPaginasClientes, setTotalPaginasClientes] = useState(0)
  const [clienteSeleccionadoId, setClienteSeleccionadoId] = useState(null)
  const [detalleCitasCliente, setDetalleCitasCliente] = useState(null)
  const [cargandoDetalleCliente, setCargandoDetalleCliente] = useState(false)
  const [errorDetalleCliente, setErrorDetalleCliente] = useState('')
  const [citas, setCitas] = useState([])
  const [diasBloqueados, setDiasBloqueados] = useState(new Map())
  const [bloqueos, setBloqueos] = useState([])
  const [bloqueosMes, setBloqueosMes] = useState([])
  const [diasDisponibles, setDiasDisponibles] = useState(new Set())
  const [huecosDisponibles, setHuecosDisponibles] = useState(new Set())
  const [tab, setTab] = useState('citas')
  const [periodoEstadisticas, setPeriodoEstadisticas] = useState('mes')
  const [estadisticas, setEstadisticas] = useState(null)
  const [cargandoEstadisticas, setCargandoEstadisticas] = useState(false)
  const [errorEstadisticas, setErrorEstadisticas] = useState('')
  const [fechaSeleccionada, setFechaSeleccionada] = useState(hoy)
  const [mesCalendario, setMesCalendario] = useState(() => inicioMes(hoy))
  const [revision, setRevision] = useState(0)
  const [cargandoDia, setCargandoDia] = useState(true)
  const [cargandoMes, setCargandoMes] = useState(true)
  const [cargandoClientes, setCargandoClientes] = useState(false)
  const [guardando, setGuardando] = useState(false)
  const [error, setError] = useState('')
  const [menuAbierto, setMenuAbierto] = useState(false)
  const [busquedaClientes, setBusquedaClientes] = useState('')
  const [paginaClientes, setPaginaClientes] = useState(1)
  const [desdeBloqueo, setDesdeBloqueo] = useState(TRAMOS[0])
  const [hastaBloqueo, setHastaBloqueo] = useState(TRAMOS[TRAMOS.length - 1])
  const [motivoBloqueo, setMotivoBloqueo] = useState('Descanso')
  const [dialogo, setDialogo] = useState(null)
  const [toast, setToast] = useState({ mensaje: '', tipo: '', detalle: false })
  const [conflictoCita, setConflictoCita] = useState(null)
  const [subiendoPlantilla, setSubiendoPlantilla] = useState(false)
  const dialogoAbierto = dialogo !== null
  const menuRef = useRef(null)
  const sidebarMenuRef = useRef(null)
  const tabsRef = useRef(null)
  const avatarRef = useRef(null)
  const sidebarAvatarRef = useRef(null)
  const volverRef = useRef(null)
  const plantillaInputRef = useRef(null)

  const displayError = error || authError

  useEffect(() => {
    let active = true
    const fecha = claveFecha(fechaSeleccionada)
    Promise.all([
      consultarCitasAdmin(fecha),
      consultarBloqueosAdmin(fecha, fecha),
      consultarHuecosDisponibles(fecha),
    ])
      .then(([appointments, blocked, slots]) => {
        if (!active) return
        setCitas(appointments)
        setBloqueos(blocked.horarios)
        setHuecosDisponibles(new Set(slots))
        setDiasBloqueados((current) => new Map([
          ...Array.from(current).filter(([date]) => date !== fecha),
          ...blocked.dias.map((day) => [day.fecha, day]),
        ]))
      })
      .catch((requestError) => {
        if (active) setError(requestError.message)
      })
      .finally(() => {
        if (active) setCargandoDia(false)
      })
    return () => {
      active = false
    }
  }, [fechaSeleccionada, revision])

  useEffect(() => {
    let active = true
    const year = mesCalendario.getFullYear()
    const month = String(mesCalendario.getMonth() + 1).padStart(2, '0')
    const start = `${year}-${month}-01`
    const end = claveFecha(new Date(year, mesCalendario.getMonth() + 1, 0))
    Promise.all([
      consultarDiasDisponibles(`${year}-${month}`),
      consultarBloqueosAdmin(start, end),
    ])
      .then(([availableDates, blocked]) => {
        if (!active) return
        setDiasDisponibles(new Set(availableDates))
        setBloqueosMes(blocked.horarios)
        setDiasBloqueados((current) => {
          const next = new Map(Array.from(current).filter(([date]) => date < start || date > end))
          blocked.dias.forEach((day) => next.set(day.fecha, day))
          return next
        })
      })
      .catch((requestError) => {
        if (active) setError(requestError.message)
      })
      .finally(() => {
        if (active) setCargandoMes(false)
      })
    return () => {
      active = false
    }
  }, [mesCalendario, revision])

  useEffect(() => {
    if (tab !== 'clientes') return undefined

    let active = true
    const timer = window.setTimeout(() => {
      consultarUsuariosAdmin({
        page: paginaClientes - 1,
        size: CLIENTES_POR_PAGINA,
        search: busquedaClientes,
      })
        .then((pagina) => {
          if (!active) return
          setClientesPagina(pagina.content)
          setTotalClientes(pagina.totalElements)
          setTotalPaginasClientes(pagina.totalPages)
          if (paginaClientes !== pagina.page + 1) {
            setPaginaClientes(pagina.page + 1)
          }
        })
        .catch((requestError) => {
          if (active) {
            setTotalClientes(0)
            setTotalPaginasClientes(0)
            setError(requestError.message)
          }
        })
        .finally(() => {
          if (active) setCargandoClientes(false)
        })
    }, 200)

    return () => {
      active = false
      window.clearTimeout(timer)
    }
  }, [tab, paginaClientes, busquedaClientes, revision])

  useEffect(() => {
    if (clienteSeleccionadoId === null) return undefined

    let active = true
    consultarCitasClienteAdmin(clienteSeleccionadoId)
      .then((detalle) => {
        if (active) setDetalleCitasCliente(detalle)
      })
      .catch((requestError) => {
        if (active) setErrorDetalleCliente(requestError.message)
      })
      .finally(() => {
        if (active) setCargandoDetalleCliente(false)
      })
    return () => {
      active = false
    }
  }, [clienteSeleccionadoId, revision])

  useEffect(() => {
    if (tab !== 'estadisticas') return undefined

    let active = true
    consultarEstadisticasAdmin(periodoEstadisticas)
      .then((result) => {
        if (active) setEstadisticas(result)
      })
      .catch((requestError) => {
        if (active) setErrorEstadisticas(requestError.message)
      })
      .finally(() => {
        if (active) setCargandoEstadisticas(false)
      })
    return () => {
      active = false
    }
  }, [tab, periodoEstadisticas, revision])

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
      if (
        !menuRef.current?.contains(event.target)
        && !avatarRef.current?.contains(event.target)
        && !sidebarMenuRef.current?.contains(event.target)
        && !sidebarAvatarRef.current?.contains(event.target)
      ) {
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

  useEffect(() => {
    if (!toast.mensaje || toast.detalle) return undefined
    const timer = window.setTimeout(() => setToast({ mensaje: '', tipo: '', detalle: false }), 2800)
    return () => window.clearTimeout(timer)
  }, [toast])

  function mostrarToast(mensaje, tipo = '', detalle = false) {
    setToast({ mensaje, tipo, detalle })
  }

  function cambiarTab(nextTab) {
    setMenuAbierto(false)
    if (nextTab === tab) return
    setTab(nextTab)
    setError('')
    if (nextTab === 'clientes' && tab !== 'clientes') {
      setCargandoClientes(true)
      setClientesPagina([])
    }
    if (nextTab === 'estadisticas') {
      setCargandoEstadisticas(true)
      setErrorEstadisticas('')
    }
  }

  function cerrarDialogo() {
    setDialogo(null)
  }

  function seleccionarFecha(fecha) {
    if (claveFecha(fecha) === claveFecha(fechaSeleccionada)) return

    setError('')
    setCargandoDia(true)
    setCitas([])
    setBloqueos([])
    setHuecosDisponibles(new Set())
    setFechaSeleccionada(fecha)
  }

  function cambiarMesCalendario(offset) {
    setError('')
    setCargandoMes(true)
    setDiasDisponibles(new Set())
    setBloqueosMes([])
    setMesCalendario((fecha) => new Date(fecha.getFullYear(), fecha.getMonth() + offset, 1))
  }

  function refrescarDatos() {
    setError('')
    setCargandoDia(true)
    setCargandoMes(true)
    if (tab === 'clientes') {
      setCargandoClientes(true)
      setClientesPagina([])
    }
    setCitas([])
    setBloqueos([])
    setHuecosDisponibles(new Set())
    setClienteSeleccionadoId(null)
    if (tab === 'estadisticas') {
      setCargandoEstadisticas(true)
      setErrorEstadisticas('')
    }
    setRevision((actual) => actual + 1)
  }

  function cambiarPaginaClientes(pagina) {
    setCargandoClientes(true)
    setClientesPagina([])
    setPaginaClientes(pagina)
    setClienteSeleccionadoId(null)
    setDetalleCitasCliente(null)
  }

  function alternarDetalleCliente(clienteId) {
    const nextId = clienteSeleccionadoId === String(clienteId) ? null : String(clienteId)
    setClienteSeleccionadoId(nextId)
    setDetalleCitasCliente(null)
    setErrorDetalleCliente('')
    setCargandoDetalleCliente(nextId !== null)
  }

  function confirmarDialogo() {
    if (!dialogo) return
    void ejecutarOperacion(dialogo.onConfirm, dialogo.mensajeExito)
  }

  function citaEn(fecha, tramo) {
    const dia = claveFecha(fecha)
    return citas.find((cita) => cita.estado === 'CONFIRMADA'
      && fechaDeIso(cita.inicio) === dia
      && minutosDeIso(cita.inicio) === tramo)
  }

  function bloqueoEn(fecha, tramo) {
    const dia = claveFecha(fecha)
    return bloqueos.find((bloqueo) => bloqueo.fecha === dia
      && minutosDeHora(bloqueo.horaInicio) < tramo + 40
      && minutosDeHora(bloqueo.horaFin) > tramo)
  }

  function motivoDiaCerrado(fecha) {
    const cierre = diasBloqueados.get(claveFecha(fecha))
    return cierre ? (cierre.motivo || 'Día bloqueado por administración.') : null
  }

  async function ejecutarOperacion(peticion, mensajeExito) {
    if (!peticion) return
    setGuardando(true)
    setError('')
    try {
      const resultado = await peticion()
      refrescarDatos()
      setDialogo(null)
      const mensaje = typeof mensajeExito === 'function' ? mensajeExito(resultado) : mensajeExito
      mostrarToast(mensaje, '', typeof mensaje === 'string' && mensaje.includes('\n'))
    } catch (requestError) {
      if (requestError.status === 409
          && requestError.data?.citaId
          && requestError.data?.inicio) {
        setDialogo(null)
        setConflictoCita(requestError.data)
        setError('')
        return
      }
      setError(requestError.message)
      mostrarToast(requestError.message, 'bad')
    } finally {
      setGuardando(false)
    }
  }

  function cambiarFechaDesdeInput(valor) {
    if (valor) seleccionarFecha(diaMediodia(valor))
  }

  function bloquearVarios() {
    const inicio = TRAMOS.indexOf(Number(desdeBloqueo))
    const fin = TRAMOS.indexOf(Number(hastaBloqueo))
    if (fin < inicio) {
      mostrarToast('La hora final debe ser posterior a la inicial', 'bad')
      return
    }
    bloquearTramos(TRAMOS.slice(inicio, fin + 1), motivoBloqueo.trim() || 'Descanso')
  }

  function bloquearTramos(tramos, motivo) {
    const afectadas = tramos
      .map((tramo) => citaEn(fechaSeleccionada, tramo))
      .filter(Boolean)
    const inicio = Math.min(...tramos)
    const fin = Math.max(...tramos) + 40
    const request = () => bloquearHorarioAdmin(
      claveFecha(fechaSeleccionada),
      formatoHora(inicio),
      formatoHora(fin),
      motivo,
    )
    const mensajeExito = (resultado) => {
      if (!resultado.citasCanceladas) return 'Tramo bloqueado.'
      const detalle = (resultado.citasCanceladasDetalle || []).map(textoCitaCancelada)
      if (detalle.length) {
        return `Bloqueo guardado. Se cancelaron ${resultado.citasCanceladas} cita(s):\n${detalle.join('\n')}`
      }
      return `Bloqueo guardado. Se cancelaron ${resultado.citasCanceladas} cita(s) y se avisará por correo a los clientes afectados.`
    }

    if (!afectadas.length) {
      void ejecutarOperacion(request, mensajeExito)
      return
    }
    setDialogo({
      title: 'Hay citas en este tramo',
      text: textoConfirmacionBloqueo(afectadas),
      confirmText: 'Cancelar citas y bloquear',
      confirmStyle: 'd',
      onConfirm: request,
      mensajeExito,
    })
  }

  function crearCita(tramo) {
    let seleccionado = null
    const buscarInicial = ''
    const estadoInicial = { busqueda: buscarInicial, seleccionado }

    function DialogoCrearCita() {
      const [busqueda, setBusqueda] = useState(estadoInicial.busqueda)
      const [clienteSeleccionado, setClienteSeleccionado] = useState(estadoInicial.seleccionado)
      const [clientesEncontrados, setClientesEncontrados] = useState([])
      const [buscandoClientes, setBuscandoClientes] = useState(true)
      const [errorBusqueda, setErrorBusqueda] = useState('')

      useEffect(() => {
        let active = true
        setBuscandoClientes(true)
        setErrorBusqueda('')
        const timer = window.setTimeout(() => {
          consultarUsuariosAdmin({
            page: 0,
            size: 6,
            search: busqueda,
            estado: 'ACTIVO',
          })
            .then((pagina) => {
              if (active) setClientesEncontrados(pagina.content)
            })
            .catch((requestError) => {
              if (active) setErrorBusqueda(requestError.message)
            })
            .finally(() => {
              if (active) setBuscandoClientes(false)
            })
        }, 200)

        return () => {
          active = false
          window.clearTimeout(timer)
        }
      }, [busqueda])

      function elegirCliente(cliente) {
        seleccionado = cliente.id
        setClienteSeleccionado(cliente.id)
        setDialogo((actual) => actual ? { ...actual, confirmDisabled: false } : actual)
      }

      return (
        <div className="barber-create-dialog">
          <input
            aria-label="Buscar cliente"
            className="barber-input barber-create-search"
            onChange={(event) => {
              seleccionado = null
              setClienteSeleccionado(null)
              setClientesEncontrados([])
              setDialogo((actual) => actual ? { ...actual, confirmDisabled: true } : actual)
              setBusqueda(event.target.value)
            }}
            placeholder="Nombre, teléfono o correo…"
            type="search"
            value={busqueda}
          />
          <div aria-live="polite" className="barber-client-results">
            {clientesEncontrados.map((cliente) => (
              <button
                className={`barber-client-result ${clienteSeleccionado === cliente.id ? 'is-selected' : ''}`}
                key={cliente.id}
                onClick={() => elegirCliente(cliente)}
                type="button"
              >
                <strong>{cliente.nombre} {cliente.apellidos}</strong>
                <small>{cliente.telefono} · {cliente.email}</small>
              </button>
            ))}
            {buscandoClientes && <p role="status">Buscando clientes...</p>}
            {errorBusqueda && <p role="alert">{errorBusqueda}</p>}
            {!buscandoClientes && !errorBusqueda && !clientesEncontrados.length
              && <p>Ningún cliente coincide.</p>}
          </div>
        </div>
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
        return crearCitaAdmin(
          seleccionado,
          claveFecha(fechaSeleccionada),
          formatoHora(tramo),
        )
      },
      mensajeExito: 'Cita creada.',
    })
  }

  function cancelarCita(cita) {
    setDialogo({
      title: '¿Cancelar la cita?',
      text: textoCitaCancelada(cita),
      confirmText: 'Sí, cancelar',
      confirmStyle: 'd',
      onConfirm: () => cancelarCitaAdmin(cita.id),
      mensajeExito: 'Cita cancelada.',
    })
  }

  function eliminarClientePendiente(cliente) {
    setDialogo({
      title: '¿Eliminar esta cuenta pendiente?',
      text: `Se eliminará la cuenta de ${cliente.nombre} ${cliente.apellidos}. La solicitud se procesa de forma segura y el cliente desaparecerá de la lista.`,
      confirmText: 'Eliminar cuenta',
      confirmStyle: 'd',
      onConfirm: () => eliminarUsuarioAdmin(cliente.id),
      mensajeExito: 'Eliminación solicitada; la cuenta se quitará de la lista.',
    })
  }

  function desactivarCliente(cliente) {
    if (cliente.estado === 'INACTIVO') {
      void ejecutarOperacion(
        () => reactivarUsuarioAdmin(cliente.id),
        'Cuenta reactivada como PENDIENTE; el usuario debe verificar su correo.',
      )
      return
    }

    setDialogo({
      title: '¿Desactivar cliente?',
      text: `${cliente.nombre} no podrá iniciar sesión ni reservar. Sus citas se conservan.`,
      confirmText: 'Desactivar',
      confirmStyle: 'd',
      onConfirm: () => desactivarUsuarioAdmin(cliente.id),
      mensajeExito: 'Cliente desactivado.',
    })
  }

  function desbloquearDiaSeleccionado() {
    const fecha = claveFecha(fechaSeleccionada)
    void ejecutarOperacion(() => desbloquearDiaAdmin(fecha), 'Día desbloqueado.')
  }

  function descargarPlantilla() {
    try {
      const year = mesCalendario.getFullYear()
      const month = mesCalendario.getMonth()
      const content = crearPlantillaXlsx(year, month, formatoMes(mesCalendario))
      const url = URL.createObjectURL(new Blob([content], {
        type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
      }))
      const link = document.createElement('a')
      link.href = url
      link.download = `hair-cierres-${year}-${String(month + 1).padStart(2, '0')}.xlsx`
      link.click()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch {
      setError('No se pudo generar la plantilla .xlsx. Vuelve a intentarlo.')
    }
  }

  async function subirPlantilla(event) {
    const file = event.target.files?.[0]
    if (!file) return
    setSubiendoPlantilla(true)
    setError('')
    try {
      const result = await importarPlantillaAdmin(file)
      setMesCalendario(new Date(result.anio, result.mes - 1, 1))
      refrescarDatos()
      const detalles = (result.citasCanceladasDetalle || []).map(textoCitaCancelada)
      const resumen = `Plantilla aplicada: ${result.diasBloqueados} días bloqueados y ${result.citasCanceladas} citas canceladas.`
      mostrarToast(
        detalles.length ? `${resumen}\n${detalles.join('\n')}` : resumen,
        '',
        detalles.length > 0,
      )
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setSubiendoPlantilla(false)
      event.target.value = ''
    }
  }

  async function cancelarCitaConflictiva() {
    if (!conflictoCita) return
    setGuardando(true)
    setError('')
    try {
      await cancelarCitaAdmin(conflictoCita.citaId)
      setConflictoCita(null)
      refrescarDatos()
      mostrarToast('Cita cancelada. Ya puedes volver a crear la nueva.')
    } catch (requestError) {
      setError(requestError.message)
    } finally {
      setGuardando(false)
    }
  }

  function vistaCitas() {
    const clave = claveFecha(fechaSeleccionada)
    const motivo = motivoDiaCerrado(fechaSeleccionada)

    if (motivo) {
      return (
        <>
          <div className="barber-day-nav">
            <button
              aria-label="Día anterior"
              className="barber-icon-button"
              onClick={() => seleccionarFecha(sumarDias(fechaSeleccionada, -1))}
              type="button"
            >
              ‹
            </button>
            <div className="barber-day-title"><strong>{formatoDia(fechaSeleccionada)}</strong></div>
            <button
              aria-label="Día siguiente"
              className="barber-icon-button"
              onClick={() => seleccionarFecha(sumarDias(fechaSeleccionada, 1))}
              type="button"
            >
              ›
            </button>
          </div>
          <div className="barber-actions barber-date-actions">
            <button
              className="barber-button barber-today"
              onClick={() => seleccionarFecha(hoy)}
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
          <div className="barber-empty">
            {motivo} Para abrirlo, quita la X en la plantilla mensual y vuelve a subirla.
          </div>
          <div className="barber-actions">
            <button className="barber-button" onClick={() => cambiarTab('calendario')} type="button">
              Ir al Calendario
            </button>
            <button
              className="barber-button barber-primary"
              disabled={guardando || cargandoDia}
              onClick={desbloquearDiaSeleccionado}
              type="button"
            >
              Desbloquear día
            </button>
          </div>
        </>
      )
    }

    const citasDia = citas.filter((cita) => cita.estado === 'CONFIRMADA').length
    const tramosBloqueados = TRAMOS.filter((tramo) => bloqueoEn(fechaSeleccionada, tramo))
    const filas = TRAMOS.map((tramo) => {
      const fechaTramo = citaFecha(fechaSeleccionada, tramo)
      const cita = citaEn(fechaSeleccionada, tramo)
      const bloqueo = bloqueoEn(fechaSeleccionada, tramo)
      const pasado = fechaTramo < ahora
      const disponible = Array.from(huecosDisponibles)
        .some((hora) => hora.slice(0, 5) === formatoHora(tramo))
      let clase = ''
      let accion = ''

      if (cita) {
        clase = 'is-cita'
        accion = (
          <button
            className="barber-small barber-danger"
            disabled={guardando || cargandoDia}
            onClick={() => cancelarCita(cita)}
            type="button"
          >
            Cancelar
          </button>
        )
      } else if (bloqueo) {
        clase = 'is-blocked'
      } else if (disponible) {
        accion = (
          <button
            className="barber-small barber-primary"
            disabled={guardando || cargandoDia}
            onClick={() => crearCita(tramo)}
            type="button"
          >
            + Cita
          </button>
        )
      }
      const informacion = cita
        ? (
          <>
            <strong>{cita.nombre || 'Cliente'} {cita.apellidos || ''}</strong>
            <small>{cita.telefono || 'Cita confirmada'}{cita.telefono ? ' · Cita confirmada' : ''}</small>
          </>
        )
        : bloqueo
          ? <><strong>🔒 {bloqueo.motivo}</strong><small>Tramo bloqueado</small></>
          : <span className="barber-free">{disponible ? 'Libre' : pasado ? 'Pasado' : 'No disponible'}</span>

      let candado = null
      if (!pasado && (disponible || bloqueo)) {
        candado = (
          <button
            aria-label={`${bloqueo ? 'Desbloquear' : 'Bloquear'} tramo ${formatoHora(tramo)}`}
            className="barber-small"
            disabled={guardando || cargandoDia}
            onClick={() => {
              if (bloqueo) {
                void ejecutarOperacion(
                  () => desbloquearHorarioAdmin(bloqueo.id),
                  'Tramo desbloqueado.',
                )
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
          <span className={`barber-time ${cita ? 'is-cita-time' : ''}`}>{formatoHora(tramo)}</span>
          <div className="barber-info">{informacion}</div>
          {accion}
          {candado}
        </div>
      )
    })

    return (
      <>
        <div className="barber-day-nav">
          <button
            aria-label="Día anterior"
            className="barber-icon-button"
            onClick={() => seleccionarFecha(sumarDias(fechaSeleccionada, -1))}
            type="button"
          >
            ‹
          </button>
          <div className="barber-day-title"><strong>{formatoDia(fechaSeleccionada)}</strong></div>
          <button
            aria-label="Día siguiente"
            className="barber-icon-button"
            onClick={() => seleccionarFecha(sumarDias(fechaSeleccionada, 1))}
            type="button"
          >
            ›
          </button>
        </div>
        <div className="barber-actions barber-date-actions">
          <button
            className="barber-button barber-today"
            onClick={() => seleccionarFecha(hoy)}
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
          <span><strong>{tramosBloqueados.length}</strong> bloqueados</span>
          <span><strong>{Array.from(huecosDisponibles).length}</strong> libres</span>
        </div>
        <details className="barber-card barber-multi-block">
          <summary>Bloquear tramo</summary>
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
            Bloquear tramo
          </button>
          <p>Si el tramo tiene citas, se cancelarán y se avisará por correo a cada cliente.</p>
        </details>
        {filas}
      </>
    )
  }

  function informacionDia(fecha) {
    const clave = claveFecha(fecha)
    if (diasBloqueados.has(clave)) return { clase: 'blocked', marca: 'X' }
    if (fecha < hoy) return { clase: '', marca: '' }
    const tieneBloqueos = bloqueosMes.some((bloqueo) => bloqueo.fecha === clave)
    if (tieneBloqueos) return { clase: 'busy', marca: '' }
    return { clase: diasDisponibles.has(clave) ? 'available' : 'full', marca: '' }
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
            seleccionarFecha(fecha)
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
            onClick={() => cambiarMesCalendario(-1)}
            type="button"
          >
            ‹
          </button>
          <strong>{formatoMes(mesCalendario)}</strong>
          <button
            aria-label="Mes siguiente"
            className="barber-icon-button"
            onClick={() => cambiarMesCalendario(1)}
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
        {cargandoMes && <div className="barber-empty" role="status">Consultando calendario del backend...</div>}
        <div className="barber-legend">
          <span><i className="barber-square available" /> Citas disponibles</span>
          <span><i className="barber-square busy" /> Con un tramo horario bloqueado</span>
          <span><i className="barber-square blocked">X</i> Día bloqueado</span>
          <span><i className="barber-square closed" /> Día sin huecos disponibles</span>
          <span><i className="barber-square today" /> Hoy</span>
        </div>
        <div className="barber-card barber-template">
          <h3>Plantilla del mes</h3>
          <p>
            Descárgala, marca con X los días cerrados y súbela. Los sábados y domingos vienen con X; quítala para abrirlos.
            Aquí solo se bloquean días enteros. Los tramos horarios se gestionan en la pestaña de Citas.
          </p>
          <div className="barber-actions barber-template-actions">
            <button
              className="barber-button"
              disabled={subiendoPlantilla || guardando}
              onClick={() => void descargarPlantilla()}
              type="button"
            >
              Descargar .xlsx
            </button>
            <button
              className="barber-button barber-primary"
              disabled={subiendoPlantilla || guardando}
              onClick={() => plantillaInputRef.current?.click()}
              type="button"
            >
              {subiendoPlantilla ? 'Subiendo...' : 'Subir plantilla'}
            </button>
          </div>
          <input
            accept=".xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
            className="barber-file-input"
            onChange={subirPlantilla}
            ref={plantillaInputRef}
            type="file"
          />
        </div>
      </>
    )
  }

  function vistaClientes() {
    const totalPaginas = totalPaginasClientes
    const paginaActual = Math.min(paginaClientes, Math.max(totalPaginas, 1))
    const inicioPagina = (paginaActual - 1) * CLIENTES_POR_PAGINA

    return (
      <>
        <div className="barber-actions">
          <input
            aria-label="Buscar cliente"
            className="barber-input"
            onChange={(event) => {
              setBusquedaClientes(event.target.value)
              setPaginaClientes(1)
              setCargandoClientes(true)
              setClientesPagina([])
              setClienteSeleccionadoId(null)
            }}
            placeholder="Buscar cliente…"
            type="search"
            value={busquedaClientes}
          />
        </div>
        {cargandoClientes && <div className="barber-empty" role="status">Cargando clientes del backend...</div>}
        {clientesPagina.map((cliente) => (
          <div className="barber-client-entry" key={cliente.id}>
            <div className={`barber-row barber-client-row ${clienteSeleccionadoId === String(cliente.id) ? 'is-selected' : ''}`}>
              <button
                aria-controls={clienteSeleccionadoId === String(cliente.id) ? `cliente-citas-${cliente.id}` : undefined}
                aria-expanded={clienteSeleccionadoId === String(cliente.id)}
                className="barber-client-select"
                onClick={() => alternarDetalleCliente(cliente.id)}
                type="button"
              >
                <div className="barber-info">
                  <strong>
                    {cliente.nombre} {cliente.apellidos}
                    {cliente.estado === 'INACTIVO' ? ' (desactivado)' : ''}
                    {cliente.estado === 'PENDIENTE' ? ' (pendiente de verificación)' : ''}
                  </strong>
                  <small>{cliente.telefono || 'Sin teléfono'} · {cliente.email}</small>
                </div>
              </button>
              <div className="barber-client-actions">
                {cliente.estado === 'PENDIENTE' && (
                  <button
                    aria-label={`Eliminar a ${cliente.nombre} ${cliente.apellidos}`}
                    className="barber-small barber-danger"
                    disabled={guardando}
                    onClick={() => eliminarClientePendiente(cliente)}
                    type="button"
                  >
                    Eliminar
                  </button>
                )}
                <button
                  className={`barber-small ${cliente.estado === 'ACTIVO' ? 'barber-danger' : ''}`}
                  disabled={guardando || cliente.estado === 'PENDIENTE'}
                  onClick={() => desactivarCliente(cliente)}
                  type="button"
                >
                  {cliente.estado === 'ACTIVO' ? 'Desactivar' : cliente.estado === 'INACTIVO' ? 'Reactivar' : 'Pendiente'}
                </button>
              </div>
            </div>
            {clienteSeleccionadoId === String(cliente.id) && (
              <section
                aria-label={`Citas de ${cliente.nombre} ${cliente.apellidos}`}
                className="barber-client-details"
                id={`cliente-citas-${cliente.id}`}
              >
                {cargandoDetalleCliente && <p className="barber-client-detail-status" role="status">Cargando citas...</p>}
                {errorDetalleCliente && <p className="barber-client-detail-error" role="alert">{errorDetalleCliente}</p>}
                {!cargandoDetalleCliente && !errorDetalleCliente && detalleCitasCliente && (
                  <>
                    <div className="barber-client-appointment-section">
                      <h3>Cita actual</h3>
                      {detalleCitasCliente.actual
                        ? (
                          <div className="barber-client-appointment">
                            <strong>{formatoFechaHoraCita(detalleCitasCliente.actual.inicio)}</strong>
                            <span>Confirmada</span>
                          </div>
                        )
                        : <p className="barber-client-detail-status">No tiene ninguna cita futura confirmada.</p>}
                    </div>
                    <div className="barber-client-appointment-section">
                      <h3>Historial</h3>
                      {detalleCitasCliente.historial.length
                        ? (
                          <ul className="barber-client-history">
                            {detalleCitasCliente.historial.map((cita) => (
                              <li className="barber-client-appointment" key={cita.id}>
                                <strong>{formatoFechaHoraCita(cita.inicio)}</strong>
                                <span>{cita.estado === 'CANCELADA' ? 'Cancelada' : 'Confirmada'}</span>
                              </li>
                            ))}
                          </ul>
                        )
                        : <p className="barber-client-detail-status">Todavía no hay citas en su historial.</p>}
                    </div>
                  </>
                )}
              </section>
            )}
          </div>
        ))}
        {totalPaginas > 1 && !cargandoClientes && (
          <nav aria-label="Paginación de clientes" className="barber-pagination">
            <span className="barber-pagination-status">
              Mostrando {inicioPagina + 1}–{Math.min(inicioPagina + clientesPagina.length, totalClientes)} de {totalClientes}
            </span>
            <div className="barber-pagination-controls">
              <button
                className="barber-small"
                disabled={paginaActual === 1}
                onClick={() => cambiarPaginaClientes(paginaActual - 1)}
                type="button"
              >
                Anterior
              </button>
              <span aria-live="polite" className="barber-pagination-page">
                Página {paginaActual} de {totalPaginas}
              </span>
              <button
                className="barber-small"
                disabled={paginaActual === totalPaginas}
                onClick={() => cambiarPaginaClientes(paginaActual + 1)}
                type="button"
              >
                Siguiente
              </button>
            </div>
          </nav>
        )}
        {!cargandoClientes && !totalClientes && (
          <div className="barber-empty">
            {busquedaClientes.trim() ? 'Ningún cliente coincide.' : 'No hay clientes registrados.'}
          </div>
        )}
      </>
    )
  }

  function vistaEstadisticas() {
    const usuarios = estadisticas?.usuariosPeriodo
    const totalUsuarios = usuarios ? usuarios.anteriores + usuarios.nuevos : 0
    const porcentajeNuevos = totalUsuarios
      ? Math.round((usuarios.nuevos / totalUsuarios) * 100)
      : 0
    const porcentajeAnteriores = totalUsuarios ? 100 - porcentajeNuevos : 0
    const citasMensuales = estadisticas?.citasCompletadasUltimos12Meses || []
    const maxCitas = Math.max(1, ...citasMensuales.map((mes) => mes.cantidad))
    const etiquetaVariacion = etiquetaCrecimientoUsuarios(usuarios)
    const etiquetaPeriodo = {
      mes: 'este mes',
      trimestre: 'los últimos 3 meses',
      ano: 'este año',
    }[periodoEstadisticas]

    return (
      <section aria-labelledby="statistics-title" className="barber-statistics">
        <div className="barber-statistics-heading">
          <h2 id="statistics-title">Estadísticas</h2>
          <label>
            Período de usuarios
            <select
              className="barber-input"
              onChange={(event) => {
                setCargandoEstadisticas(true)
                setErrorEstadisticas('')
                setPeriodoEstadisticas(event.target.value)
              }}
              value={periodoEstadisticas}
            >
              <option value="mes">Este mes</option>
              <option value="trimestre">Últimos 3 meses</option>
              <option value="ano">Este año</option>
            </select>
          </label>
        </div>
        {cargandoEstadisticas && <p className="barber-statistics-status" role="status">Cargando estadísticas...</p>}
        {errorEstadisticas && <p className="barber-statistics-error" role="alert">{errorEstadisticas}</p>}
        {!cargandoEstadisticas && !errorEstadisticas && estadisticas && (
          <>
            <article className="barber-stat-card">
              <h3>Ingresos estimados · {etiquetaPeriodo}</h3>
              <strong className="barber-stat-revenue">
                {estadisticas.ingresosEstimadosPeriodo.toLocaleString('es-ES', {
                  style: 'currency',
                  currency: 'EUR',
                  minimumFractionDigits: 2,
                })}
              </strong>
              <p>{estadisticas.citasConfirmadasPeriodo} citas confirmadas · 7 € por cita</p>
            </article>

            <article className="barber-stat-card">
              <h3>Base de usuarios: previos vs. nuevos</h3>
              <div aria-label="Proporción de usuarios previos y nuevos" className="barber-user-percentages">
                <span>{porcentajeAnteriores}%</span>
                <span>{porcentajeNuevos}%</span>
              </div>
              <div
                aria-label={`${porcentajeAnteriores}% usuarios previos y ${porcentajeNuevos}% usuarios nuevos`}
                className="barber-user-stacked-bar"
                role="img"
              >
                <span style={{ width: `${porcentajeAnteriores}%` }} />
                <span style={{ width: `${porcentajeNuevos}%` }} />
              </div>
              <div className="barber-user-counts">
                <span>{usuarios?.anteriores || 0} usuarios previos</span>
                <span>+{usuarios?.nuevos || 0} usuarios nuevos</span>
              </div>
              <p className="barber-stat-contrast">{etiquetaVariacion}</p>
            </article>

            <article className="barber-stat-card">
              <h3>Citas completadas · últimos 12 meses</h3>
              <div aria-label="Citas completadas por mes" className="barber-monthly-chart">
                {citasMensuales.map((mes) => {
                  const [year, month] = mes.mes.split('-').map(Number)
                  const label = new Intl.DateTimeFormat('es-ES', { month: 'short' })
                    .format(new Date(year, month - 1, 1))
                  const height = mes.cantidad ? Math.max(5, (mes.cantidad / maxCitas) * 100) : 0
                  return (
                    <div className="barber-month-column" key={mes.mes}>
                      <strong>{mes.cantidad}</strong>
                      <div className="barber-month-bar-track">
                        <span style={{ height: `${height}%` }} />
                      </div>
                      <small>{label}</small>
                    </div>
                  )
                })}
              </div>
            </article>
          </>
        )}
      </section>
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
      {conflictoCita && (
        <section aria-live="assertive" className="barber-auth-error barber-booking-conflict" role="alert">
          <div>
            <strong>Este cliente ya tiene una cita confirmada.</strong>
            <span>
              {' '}{formatoDia(diaMediodia(fechaDeIso(conflictoCita.inicio)))}
              {' a las '}{formatoHora(minutosDeIso(conflictoCita.inicio))}.
              Cancélala antes de crear otra.
            </span>
          </div>
          <button
            className="barber-small barber-danger"
            disabled={guardando}
            onClick={() => void cancelarCitaConflictiva()}
            type="button"
          >
            Cancelar cita
          </button>
          <button
            aria-label="Cerrar aviso"
            className="barber-small barber-conflict-close"
            disabled={guardando}
            onClick={() => setConflictoCita(null)}
            type="button"
          >
            ×
          </button>
          {error && <span className="barber-conflict-error">{error}</span>}
        </section>
      )}
      {displayError && !conflictoCita && (
        <p className="barber-auth-error" role="alert">
          {displayError}
          <button
            className="barber-small"
            disabled={guardando}
            onClick={refrescarDatos}
            type="button"
          >
            Reintentar
          </button>
        </p>
      )}
      <nav className="barber-tabs" ref={tabsRef} role="tablist">
        <div className="barber-sidebar-profile">
          <button
            aria-expanded={menuAbierto}
            aria-haspopup="menu"
            className="barber-sidebar-profile-button"
            onClick={() => setMenuAbierto((abierto) => !abierto)}
            ref={sidebarAvatarRef}
            type="button"
          >
            <span className="barber-sidebar-avatar" aria-hidden="true">{iniciales(profile)}</span>
            <span className="barber-sidebar-profile-copy">
              <strong>{profile?.nombre} {profile?.apellidos}</strong>
              <small>{profile?.email}</small>
            </span>
            <span aria-hidden="true">{menuAbierto ? '⌃' : '⌄'}</span>
          </button>
          {menuAbierto && (
            <div className="barber-sidebar-profile-menu" ref={sidebarMenuRef} role="menu">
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
        </div>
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
        <button
          aria-selected={tab === 'estadisticas'}
          className="barber-tab"
          onClick={() => cambiarTab('estadisticas')}
          role="tab"
          type="button"
        >
          Estadísticas
        </button>
      </nav>
      <main className="barber-content">
        {tab === 'citas' && vistaCitas()}
        {tab === 'calendario' && vistaCalendario()}
        {tab === 'clientes' && vistaClientes()}
        {tab === 'estadisticas' && vistaEstadisticas()}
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
              disabled={guardando || dialogo.confirmDisabled}
                onClick={confirmarDialogo}
                type="button"
              >
                {dialogo.confirmText}
              </button>
            </div>
          </div>
        </div>
      )}
      {toast.mensaje && (
        <div className={`barber-toast ${toast.tipo === 'bad' ? 'bad' : ''} ${toast.detalle ? 'detailed' : ''}`} role="status">
          {toast.mensaje}
          {toast.detalle && (
            <button
              aria-label="Cerrar detalles"
              className="barber-toast-close"
              onClick={() => setToast({ mensaje: '', tipo: '', detalle: false })}
              type="button"
            >
              ×
            </button>
          )}
        </div>
      )}
    </div>
  )
}

export default BarberApp

package com.dctcinema.nativebeta
import org.junit.Test
import org.junit.Assert.*

class TicketParserTest {
    @Test fun bookingDetails(){
        val f=TicketParser.parse("""BookMyShow
Movie: Dune
PVR IMAX Jaipur
Show date: 17 Dec 2026
Show time: 7:05 AM
Seats: G12, G13
Booking ID: ABC12345
Ticket price: Rs. 600.00
Amount paid: Rs. 420.00""")
        assertEquals("Dune",f.title)
        assertEquals("PVR IMAX Jaipur",f.cinema)
        assertEquals("IMAX",f.format)
        assertEquals("2026-12-17",f.date)
        assertEquals("07:05",f.time)
        assertEquals("G12, G13",f.seats)
        assertEquals("ABC12345",f.bookingId)
        assertEquals("BookMyShow",f.platform)
        assertEquals("600.00",f.original?.toPlainString())
        assertEquals("420.00",f.paid?.toPlainString())
    }
    @Test fun noInventedPrice(){
        val f=TicketParser.parse("Movie: Dune\nShow time: 12:30 PM\n2D\nSeats:\nA-1, A-2")
        assertNull(f.original)
        assertNull(f.paid)
        assertEquals("12:30",f.time)
        assertEquals("Standard",f.format)
        assertEquals("A1, A2",f.seats)
    }
    @Test fun invalidDate(){assertNull(TicketParser.parse("Movie: Dune\nShow date: 31/02/2026").date)}
    @Test fun overnightTime(){assertEquals("00:05",TicketParser.parse("Show time: 12:05 AM").time)}
}
